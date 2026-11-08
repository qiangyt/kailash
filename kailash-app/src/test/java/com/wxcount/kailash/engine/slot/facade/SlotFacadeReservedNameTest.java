/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.SlotDriverRegistry;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SnapshotQuotaGuard;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SlotFacadeReservedNameTest {

  private static final String CATEGORY = "engine-test";

  private SlotRepository slotStore;
  private SlotService service;
  private InstanceService instanceService;

  @BeforeEach
  void setUp() {
    SlotDriverRegistry registry = mock(SlotDriverRegistry.class);
    SlotDriver driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    when(driver.requiresInstances()).thenReturn(true);
    when(registry.get(CATEGORY)).thenReturn(driver);
    slotStore = LoopbackRepositories.slotRepository();
    instanceService = mock(InstanceService.class);
    service =
        new SlotService(
            registry,
            new SpecModuleRegistry(List.of()),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            mock(SnapshotStore.class),
            new CategoryEnablement(
                new MockEnvironment()
                    .withProperty("kailash.plugin." + CATEGORY + ".enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            instanceService,
            mock(InstanceRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            noRelay(),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService());
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> noRelay() {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(null);
    return provider;
  }

  @Test
  @DisplayName("requestedCredentials.username == instance admin name → 400 reserved")
  void acquire_reservedAdminUsername_rejected400() {

    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName("ut-pg");
    entity.setEndpoint("jdbc:postgresql://ut:5432/kailash");
    entity.setAdminCredentials(new SlotCredentials("postgres", "admin-pw", null));
    when(instanceService.selectAndLock(anyString(), any(), anyString(), any(), any()))
        .thenReturn(new PlacedInstance(entity, List.of(), false, false));

    SlotSpec spec = reservedSpec("postgres");
    assertThatThrownBy(
            () ->
                service.assembleAndPersistAllocating(
                    acquireRequest(spec), "owner-1", null, PlacementIdentity.PLATFORM))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("reserved");
    assertThat(slotStore.count()).as("no slot row must be written").isZero();
  }

  @Test
  @DisplayName(
      "requestedCredentials.username != admin name -> placed normally with a row written (check 1 does not false-positive)")
  void acquire_nonReservedUsername_placedNormally() {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName("ut-pg");
    entity.setEndpoint("jdbc:postgresql://ut:5432/kailash");
    entity.setAdminCredentials(new SlotCredentials("postgres", "admin-pw", null));
    when(instanceService.selectAndLock(anyString(), any(), anyString(), any(), any()))
        .thenReturn(new PlacedInstance(entity, List.of(), false, false));

    service.assembleAndPersistAllocating(
        acquireRequest(reservedSpec("ku_consumer")), "owner-1", null, PlacementIdentity.PLATFORM);
    assertThat(slotStore.count()).as("slot row written").isEqualTo(1);
  }

  private com.wxcount.kailash.sdk.dto.AcquireRequest acquireRequest(SlotSpec spec) {
    spec.setTimeoutSeconds(600);
    return new com.wxcount.kailash.sdk.dto.AcquireRequest(spec);
  }

  private SlotSpec reservedSpec(String username) {
    return reservedSpec(
        username == null ? null : new SlotCredentials(username, "group-pw-123", null));
  }

  private SlotSpec reservedSpec(SlotCredentials credentials) {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("it-reserved", null);
    spec.setRequestedCredentials(credentials);
    return spec;
  }

  @Test
  @DisplayName(
      "acquire of an unknown category (no registration) -> translation-dispatch backstop fail-fast ISE (structurally enforced in driverAcquire)")
  void acquire_unknownCategory_failsFast() {

    SlotDriver driverForUnknown = mock(SlotDriver.class);
    when(driverForUnknown.supportedVersions()).thenReturn(java.util.List.of());
    when(driverForUnknown.maxCapacity()).thenReturn(50);
    SlotDriverRegistry registry2 = mock(SlotDriverRegistry.class);
    when(registry2.get("engine-test")).thenReturn(driverForUnknown);
    SlotService service2 =
        new SlotService(
            registry2,
            new SpecModuleRegistry(List.of()),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            mock(SnapshotStore.class),
            new CategoryEnablement(
                new MockEnvironment().withProperty("kailash.plugin.engine-test.enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            mock(InstanceService.class),
            mock(InstanceRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            noRelay(),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService());

    var slotEntity =
        service2.assembleAndPersistAllocating(
            acquireRequest(reservedSpec(new SlotCredentials("u1", "p1", null))),
            "owner-1",
            null,
            PlacementIdentity.PLATFORM);
    assertThatThrownBy(() -> service2.driverAcquire(slotEntity, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("no SpecModule registered");
  }
}
