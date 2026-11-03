/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.admin.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminClient;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminSession;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetInstanceClients;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetManagementException;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSchedulerPartitionAssigner;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminServiceTest {

  private static final String INSTANCE_NAME = "ut-hatchet";

  private static final InstanceHandle HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "hatchet",
          null,
          "hatchet:7077",
          "http://hatchet:8888",
          new SlotCredentials("admin@example.com", "secret", null),
          Map.of(
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_JDBC_URL,
              "jdbc:postgresql://localhost:5432/hatchet",
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_USERNAME,
              "kailash",
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_PASSWORD,
              "kailash"));

  private InstanceCatalog catalog;
  private HatchetInstanceClients instanceClients;
  private HatchetAdminClient admin;
  private HatchetAdminSession session;
  private DataSource metaPgDataSource;
  private Connection connection;
  private PreparedStatement preparedStatement;
  private ListAppender<ILoggingEvent> logEvents;
  private Logger serviceLogger;

  @BeforeEach
  void setUp() throws Exception {
    catalog = mock(InstanceCatalog.class);
    instanceClients = mock(HatchetInstanceClients.class);
    admin = mock(HatchetAdminClient.class);

    session = mock(HatchetAdminSession.class);
    when(admin.openSession()).thenReturn(session);
    metaPgDataSource = mock(DataSource.class);

    when(catalog.list("hatchet")).thenReturn(List.of(HANDLE));
    when(instanceClients.adminFor(any(InstanceHandle.class))).thenReturn(admin);

    serviceLogger = (Logger) LoggerFactory.getLogger(AdminService.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    serviceLogger.addAppender(logEvents);
  }

  @Test
  void deleteTenantBySlug_callsEngineDeleteApi() {

    String slug = "kailash-slot-test";
    String tenantId = "uuid-123";
    when(session.findTenantBySlug(slug))
        .thenReturn(Optional.of(new HatchetAdminClient.TenantInfo(tenantId, slug, "test")));
    AdminService service = new AdminService(catalog, instanceClients);

    service.deleteTenantBySlug(slug);

    verify(instanceClients).adminFor(HANDLE);
    verify(session).findTenantBySlug(slug);
    verify(session).deleteTenant(tenantId);
    verifyNoInteractions(metaPgDataSource);
  }

  @Test
  void deleteTenantBySlug_engineReturns404_throwsTenantNotFound() {
    String slug = "kailash-slot-test";
    String tenantId = "uuid-123";
    when(session.findTenantBySlug(slug))
        .thenReturn(Optional.of(new HatchetAdminClient.TenantInfo(tenantId, slug, "test")));
    doThrow(new HatchetManagementException("status=404", 404)).when(session).deleteTenant(tenantId);
    AdminService service = new AdminService(catalog, instanceClients);

    assertThatThrownBy(() -> service.deleteTenantBySlug(slug))
        .isInstanceOf(NotFoundException.class)
        .hasMessageContaining("tenant not found by slug: " + slug);
  }

  @Test
  void deleteTenantBySlug_engineDeleteFails_throwsInternalErrorExceptionWithErrorLog() {
    String slug = "kailash-slot-test";
    String tenantId = "uuid-123";
    when(session.findTenantBySlug(slug))
        .thenReturn(Optional.of(new HatchetAdminClient.TenantInfo(tenantId, slug, "test")));
    doThrow(new HatchetManagementException("status=500", 500)).when(session).deleteTenant(tenantId);
    AdminService service = new AdminService(catalog, instanceClients);

    assertThatThrownBy(() -> service.deleteTenantBySlug(slug))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("delete hatchet tenant failed");

    assertThat(
            logEvents.list.stream()
                .filter(e -> e.getLevel() == Level.ERROR)
                .anyMatch(
                    e ->
                        e.getFormattedMessage().contains("delete tenant failed")
                            && e.getFormattedMessage().contains("slug=" + slug)
                            && e.getFormattedMessage().contains("tenantId=" + tenantId)))
        .as("engine delete failure should log an error (with slug + tenantId)")
        .isTrue();
  }

  @Test
  void deleteTenantBySlug_slugNotFound_throwsNotFoundException() {

    String slug = "non-existent-slug";
    when(session.findTenantBySlug(slug)).thenReturn(Optional.empty());
    AdminService service = new AdminService(catalog, instanceClients);

    assertThatThrownBy(() -> service.deleteTenantBySlug(slug))
        .isInstanceOf(NotFoundException.class)
        .hasMessageContaining("tenant not found by slug: " + slug);
  }

  @Test
  void deleteTenantBySlug_noRegisteredInstance_throws503() {
    when(catalog.list("hatchet")).thenReturn(List.of());
    AdminService service = new AdminService(catalog, instanceClients);

    assertThatThrownBy(() -> service.deleteTenantBySlug("any-slug"))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("no registered hatchet instance");

    verifyNoInteractions(instanceClients);
  }

  @Test
  void deleteTenantBySlug_multipleRegisteredInstances_throws400() {
    InstanceHandle second =
        new InstanceHandle(
            "ut-hatchet-2",
            "hatchet",
            null,
            "hatchet2:7077",
            "http://hatchet2:8888",
            new SlotCredentials("admin@example.com", "secret", null),
            Map.of());
    when(catalog.list("hatchet")).thenReturn(List.of(HANDLE, second));
    AdminService service = new AdminService(catalog, instanceClients);

    assertThatThrownBy(() -> service.deleteTenantBySlug("any-slug"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("multiple hatchet instances registered")
        .hasMessageContaining("does not yet support instance selection");
    verifyNoInteractions(instanceClients);
  }
}
