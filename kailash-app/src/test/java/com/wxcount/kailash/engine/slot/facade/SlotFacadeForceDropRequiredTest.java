/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.SnapshotStoreProviders;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.engine.slot.service.SnapshotQuotaGuard;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeForceDropRequiredTest {

  private static final String LEGACY_REDIS = "redis";
  private static final String REDIS_PINNED = "redis-pinned";
  private static final String REDIS_NS = "redis-ns";

  private SlotRepository slotStore;
  private SlotDriver driver;
  private RelayLifecycle relayLifecycle;
  private SlotFacade facade;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("1", "test-root", UserRole.ROOT);
    slotStore = LoopbackRepositories.slotRepository();
    driver = mock(SlotDriver.class);
    relayLifecycle = mock(RelayLifecycle.class);
    facade = buildFacade();
  }

  private SlotFacade buildFacade() {
    InstanceService instanceService = mock(InstanceService.class);
    SlotService service =
        new SlotService(
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            LoopbackRepositories.snapshotRepository(),
            SnapshotStoreProviders.empty(),
            new CategoryEnablement(
                new MockEnvironment()
                    .withProperty("kailash.plugin." + LEGACY_REDIS + ".enabled", "true")
                    .withProperty("kailash.plugin." + REDIS_PINNED + ".enabled", "true")
                    .withProperty("kailash.plugin." + REDIS_NS + ".enabled", "true"),
                LoopbackRepositories.categoryEnablementRepository()),
            new SlotTimeoutProperties(),
            instanceService,
            mock(InstanceRepository.class),
            new MockEnvironment(),
            mock(AuditService.class),
            mock(AgentOperationService.class),
            fixedProvider(relayLifecycle),
            mock(SnapshotQuotaGuard.class),
            StubPlacementInputs.affinityService(),
            slot -> driver);
    AtomicReference<SlotFacade> self = new AtomicReference<>();
    SlotFacade built =
        new SlotFacade(
            service,
            instanceService,
            new SlotWaitProperties(),
            sleeper -> {},
            self::get,
            mock(KailashMetrics.class),
            new SlotTimeoutProperties(),
            mock(ProviderSnapshotGuard.class));
    self.set(built);
    return built;
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "release(redis-pinned, forceDrop=false): 400 FORCE_DROP_REQUIRED, row untouched, no cleanup")
  void release_dropFalseOnRedisPinned_400forceDropRequired_noCleanup() {
    String slotId = seedSlot("fdr-1", REDIS_PINNED, SlotStatus.PROVISIONED);

    assertThatThrownBy(() -> facade.release(slotId, false))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.FORCE_DROP_REQUIRED);
              assertThat(e.getMessage())
                  .contains("forceDrop=false")
                  .contains("forceDrop=true")
                  .contains(REDIS_PINNED);
            });

    SlotEntity row = slotStore.findById(slotId).orElseThrow();
    assertThat(row.getStatus())
        .as("400 must not touch slot state (定案 34: 不改状态)")
        .isEqualTo(SlotStatus.PROVISIONED);
    assertThat(row.getPrevStatus()).isNull();
    verify(relayLifecycle, never()).closeSlot(slotId, "slot returned");
    verify(driver, never()).deprovision(any(ShellRequest.class));
  }

  @Test
  @DisplayName(
      "release(redis-ns, forceDrop=false): 400 FORCE_DROP_REQUIRED, row untouched, no cleanup")
  void release_dropFalseOnRedisNs_400forceDropRequired_noCleanup() {
    String slotId = seedSlot("fdr-2", REDIS_NS, SlotStatus.ALLOCATED);

    assertThatThrownBy(() -> facade.release(slotId, false))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.FORCE_DROP_REQUIRED);
              assertThat(e.getMessage())
                  .contains("forceDrop=false")
                  .contains("forceDrop=true")
                  .contains(REDIS_NS);
            });

    SlotEntity row = slotStore.findById(slotId).orElseThrow();
    assertThat(row.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(row.getPrevStatus()).isNull();
    verify(relayLifecycle, never()).closeSlot(slotId, "slot returned");
    verify(driver, never()).deprovision(any(ShellRequest.class));
  }

  @Test
  @DisplayName(
      "release(redis, forceDrop=false): legacy pass-through unchanged (row deleted, no driver)")
  void release_dropFalseOnLegacyRedis_passesThroughUnchanged() {
    String slotId = seedSlot("fdr-3", LEGACY_REDIS, SlotStatus.ALLOCATED);

    facade.release(slotId, false);

    assertThat(slotStore.findById(slotId))
        .as("legacy redis forceDrop=false still deletes row")
        .isEmpty();
    verify(driver, never()).deprovision(any(ShellRequest.class));
    verify(relayLifecycle).closeSlot(slotId, "slot returned");
  }

  @Test
  @DisplayName(
      "release(redis-pinned, forceDrop=true): normal three-leg release (driver once, row deleted)")
  void release_dropTrueOnRedisPinned_normalReleaseUnchanged() {
    String slotId = seedSlot("fdr-4", REDIS_PINNED, SlotStatus.PROVISIONED);

    facade.release(slotId, true);

    verify(driver, times(1)).deprovision(argThat(s -> s != null && slotId.equals(s.slotId())));
    assertThat(slotStore.findById(slotId)).as("row deleted after forceDrop=true release").isEmpty();
  }

  @Test
  @DisplayName(
      "release(redis-ns, forceDrop=false) as non-owner USER: 403 before category rule (no leak)")
  void release_dropFalseOnRedisNs_nonOwnerUser_403BeforeCategoryRule() {
    String slotId = seedSlot("fdr-5", REDIS_NS, SlotStatus.PROVISIONED);
    AuthContext.set("2", "mallory", UserRole.USER);

    assertThatThrownBy(() -> facade.release(slotId, false))
        .isInstanceOf(ForbiddenException.class)
        .hasMessageContaining("belongs to another user");

    assertThat(slotStore.findById(slotId)).isPresent();
    verify(relayLifecycle, never()).closeSlot(slotId, "slot returned");
    verify(driver, never()).deprovision(any(ShellRequest.class));
  }

  private String seedSlot(String slotId, String category, SlotStatus status) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(category);
    slot.setResourceName("res-" + slotId);
    slot.setSpec(new EngineTestSlotSpec("res-" + slotId, null));
    slot.setStatus(status);
    slot.setPrevStatus(null);
    slot.setOwner("u1");
    slot.setCreatedAt(Instant.now());
    slot.setStateChangedAt(Instant.now());
    slot.setExpiresAt(Instant.now().plusSeconds(3600));
    slotStore.save(slot);
    return slotId;
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> fixedProvider(RelayLifecycle value) {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(value);
    return provider;
  }
}
