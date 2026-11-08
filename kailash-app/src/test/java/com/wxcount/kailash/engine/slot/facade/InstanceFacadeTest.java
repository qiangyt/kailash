/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectFactory;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InstanceFacadeTest {

  private InstanceService instanceService;
  private ObjectFactory<InstanceFacade> self;
  private InstanceFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    instanceService = mock(InstanceService.class);
    AtomicReference<InstanceFacade> holder = new AtomicReference<>();

    self = mock(ObjectFactory.class);
    when(self.getObject())
        .thenAnswer(
            inv -> {
              InstanceFacade target = holder.get();
              assertThat(target)
                  .as(
                      "the facade has been constructed (registerInstance/probeCycle delegate through self)")
                  .isNotNull();
              return target;
            });
    facade = new InstanceFacade(instanceService, self, mock(AuditService.class));
    holder.set(facade);
    AuthContext.set("1", "root", UserRole.ROOT);
  }

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "register/deregister as USER -> 403 forbidden (message verbatim), no service touched")
  void registerDeregisterAsUser403() {
    AuthContext.set("2", "alice", UserRole.USER);

    assertThatThrownBy(() -> facade.registerInstance("mysql", "m-1", registration()))
        .isInstanceOfSatisfying(
            ForbiddenException.class,
            e -> assertThat(e.getMessage()).contains("instance registration requires ROOT"));
    assertThatThrownBy(() -> facade.deregisterInstance("mysql", "m-1"))
        .isInstanceOfSatisfying(
            ForbiddenException.class,
            e -> assertThat(e.getMessage()).contains("instance registration requires ROOT"));

    verifyNoInteractions(instanceService);
  }

  @Test
  @DisplayName(
      "register as ROOT -> gate passes, validateAndProbe (outside tx) then persistRegistration"
          + " with plan.existing()")
  void registerAsRootOrchestratesTwoPhasesInOrder() {
    InstanceRegistration registration = registration();
    InstanceEntity existing = new InstanceEntity();
    InstanceService.RegistrationPlan plan = new InstanceService.RegistrationPlan(existing);
    InstanceDescriptor descriptor =
        new InstanceDescriptor(
            "m-1", "mysql", null, "stub://m-1", null, true, 0L, 3, "LOCAL", null);
    when(instanceService.validateAndProbe("mysql", "m-1", registration)).thenReturn(plan);
    when(instanceService.persistRegistration("mysql", "m-1", registration, existing))
        .thenReturn(descriptor);

    InstanceDescriptor out = facade.registerInstance("mysql", "m-1", registration);

    assertThat(out).isSameAs(descriptor);

    InOrder order = inOrder(instanceService);
    order.verify(instanceService).validateAndProbe("mysql", "m-1", registration);
    order.verify(instanceService).persistRegistration("mysql", "m-1", registration, existing);
  }

  @Test
  @DisplayName("deregister as ROOT -> gate passes, delegates to service.deregister")
  void deregisterAsRootDelegates() {
    facade.deregisterInstance("mysql", "m-1");

    verify(instanceService).deregister("mysql", "m-1");
  }

  @Test
  @DisplayName("listInstances as ROOT -> no gate, platform scope (tenantOf=null) to service.list")
  void listDelegatesWithoutGate() {
    when(instanceService.list("mysql", null)).thenReturn(List.of());

    assertThat(facade.listInstances("mysql")).isEmpty();

    verify(instanceService).list("mysql", null);
  }

  @Test
  @DisplayName(
      "listInstances tenant scopes: USER passes own tenant, tenant-null AGENT passes null (platform)")
  void listInstances_tenantScopesFollowTenantOf() {
    when(instanceService.list("mysql", "tenant-a")).thenReturn(List.of());
    when(instanceService.list("mysql", null)).thenReturn(List.of());

    AuthContext.set(new AuthContext.CurrentUser("2", "alice", UserRole.USER, "tenant-a"));
    facade.listInstances("mysql");
    verify(instanceService).list("mysql", "tenant-a");

    AuthContext.set(new AuthContext.CurrentUser("3", "relay", UserRole.AGENT, null));
    facade.listInstances("mysql");
    verify(instanceService).list("mysql", null);
  }

  @Test
  @DisplayName(
      "probeCycle: probeOnce outcomes -> per-outcome self-proxied updateInstanceHealth writes"
          + " (N-strikes decided healthy/failures)")
  void probeCycleWritesEachOutcomeViaSelfProxiedShortTx() {
    when(instanceService.probeOnce())
        .thenReturn(
            List.of(
                new InstanceService.ProbeOutcome(
                    "mysql", "m-1", true, true, 0, InstanceHealth.up("reachable")),

                new InstanceService.ProbeOutcome(
                    "mysql", "m-2", true, true, 1, InstanceHealth.down("refused")),

                new InstanceService.ProbeOutcome(
                    "mysql", "m-3", true, false, 3, InstanceHealth.down("refused"))));

    facade.probeCycle();

    verify(instanceService)
        .updateHealth(eq("mysql"), eq("m-1"), eq(true), any(Instant.class), eq("reachable"), eq(0));
    verify(instanceService)
        .updateHealth(eq("mysql"), eq("m-2"), eq(true), any(Instant.class), eq("refused"), eq(1));
    verify(instanceService)
        .updateHealth(eq("mysql"), eq("m-3"), eq(false), any(Instant.class), eq("refused"), eq(3));

    verify(self, times(3)).getObject();
  }

  private static InstanceRegistration registration() {
    return new InstanceRegistration(
        null,
        "stub://m-1",
        null,
        new SlotCredentials("stub-admin", "stub-pass", null),
        3,
        Map.of());
  }
}
