/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.config.SlotDriverRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.InstancePoolProperties;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InstanceServiceTest {

  private static final String CATEGORY = "postgresql";

  private StubDriver driver;
  private SlotDriverRegistry registry;
  private InstanceService service;
  private InstanceRepository instanceStore;
  private SlotRepository slotRepository;
  private InMemoryCredentialGroupStore groupStore;
  private CategoryEnablement enablement;
  private InstancePoolProperties poolProperties;

  private Logger serviceLogger;
  private ListAppender<ILoggingEvent> serviceLogEvents;
  private Level serviceLoggerOriginalLevel;

  @BeforeEach
  void setUp() {
    instanceStore = LoopbackRepositories.instanceRepository();
    slotRepository = LoopbackRepositories.slotRepository();
    groupStore = new InMemoryCredentialGroupStore();

    driver = new StubDriver(List.of("8.*", "9.*"), 16);

    enablement =
        new CategoryEnablement(
            new MockEnvironment().withProperty("kailash.plugin.postgresql.enabled", "true"),
            LoopbackRepositories.categoryEnablementRepository());

    registry = new SlotDriverRegistry(List.of(driver));

    poolProperties = new InstancePoolProperties();
    service =
        new InstanceService(
            instanceStore,
            registry,
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));

    serviceLogger = (Logger) LoggerFactory.getLogger(InstanceService.class);
    serviceLoggerOriginalLevel = serviceLogger.getLevel();
    serviceLogger.setLevel(Level.DEBUG);
    serviceLogEvents = new ListAppender<>();
    serviceLogEvents.start();
    serviceLogger.addAppender(serviceLogEvents);
  }

  @AfterEach
  void tearDown() {
    serviceLogger.detachAppender(serviceLogEvents);
    serviceLogger.setLevel(serviceLoggerOriginalLevel);
  }

  @Test
  @DisplayName("register happy path: probe up -> descriptor(healthy=true, capacity), row persisted")
  void registerHappyPath() {
    InstanceDescriptor descriptor = register(service, CATEGORY, "pg-1", reg("8.4"));
    assertThat(descriptor.name()).isEqualTo("pg-1");
    assertThat(descriptor.healthy()).isTrue();
    assertThat(descriptor.activeSlots()).isZero();
    assertThat(descriptor.capacity()).isEqualTo(10);

    assertThat(descriptor.origin()).isEqualTo("LOCAL");
    assertThat(descriptor.agentId()).isNull();
    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow();
    assertThat(row.getCapacity()).isEqualTo(10);
    assertThat(row.isHealthy()).isTrue();

    assertThat(row.getVersion()).isEqualTo("8.4");
    assertThat(row.getEndpoint()).isEqualTo("jdbc:postgresql://localhost:15432/kailash");
    assertThat(row.getAdminCredentials())
        .isEqualTo(new SlotCredentials("kailash", "kailash", null));
    assertThat(row.getAttributes()).isEmpty();
    assertThat(row.getRegisteredAt()).isNotNull();
  }

  @Test
  @DisplayName(
      "re-register same name: healthy optimistically reset to true (DOWN row flips back),"
          + " registeredAt preserved from first registration")
  void reRegister_resetsHealthAndPreservesRegisteredAt() {
    register(service, CATEGORY, "pg-1", reg("8.4"));
    Instant firstRegisteredAt =
        instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow().getRegisteredAt();

    instanceStore.updateHealth(CATEGORY, "pg-1", false, Instant.now(), "refused", 3);

    register(service, CATEGORY, "pg-1", reg("8.4"));

    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow();
    assertThat(row.isHealthy())
        .as("re-registration probe passes -> healthy optimistically reset to true")
        .isTrue();
    assertThat(row.getProbeFailures())
        .as("re-registration zeroes the consecutive failure count (D3)")
        .isZero();
    assertThat(row.getRegisteredAt())
        .as("same-name re-registration does not refresh the registration time")
        .isEqualTo(firstRegisteredAt);
  }

  @Test
  @DisplayName("register capacity at boundaries [1, maxCapacity]: 1 and 16 both accepted")
  void registerCapacityBoundariesPass() {
    assertThat(register(service, CATEGORY, "pg-min", reg("8.4", 1)).capacity()).isEqualTo(1);
    assertThat(register(service, CATEGORY, "pg-max", reg("8.4", 16)).capacity()).isEqualTo(16);
  }

  @Test
  @DisplayName(
      "re-register with version change and NO active slots: allowed (count=0 does not trip the 409 guard)")
  void versionChangeWithoutActiveSlotsPasses() {
    register(service, CATEGORY, "pg-1", reg("8.4"));

    assertThat(register(service, CATEGORY, "pg-1", reg("9.1")).version()).isEqualTo("9.1");
  }

  @Test
  @DisplayName("lockAllForCategory: returns all rows of the category in name-ascending order")
  void lockAllForCategoryReturnsRowsNameAscending() {
    register(service, CATEGORY, "pg-c", reg("8.4"));
    register(service, CATEGORY, "pg-a", reg("8.4"));
    register(service, CATEGORY, "pg-b", reg("8.4"));

    assertThat(service.lockAllForCategory(CATEGORY))
        .extracting(InstanceEntity::getName)
        .containsExactly("pg-a", "pg-b", "pg-c");
  }

  @Test
  @DisplayName("lockInstance: registered -> Optional of the locked row; unregistered -> empty")
  void lockInstanceReturnsLockedRow() {
    register(service, CATEGORY, "pg-1", reg("8.4"));

    assertThat(service.lockInstance(CATEGORY, "pg-1"))
        .isPresent()
        .get()
        .extracting(InstanceEntity::getName)
        .isEqualTo("pg-1");
    assertThat(service.lockInstance(CATEGORY, "ghost")).isEmpty();
  }

  @Test
  @DisplayName(
      "selectAndLock no eligible for requested version -> 503 message carries the requested version")
  void selectAndLockEmptyMessageCarriesVersion() {
    register(service, CATEGORY, "pg-c", reg("9.1"));

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE);
              assertThat(e.getMessage()).contains(" version 8.*");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock group pinned instance full -> 409 SLOT_PLACEMENT_CONFLICT message carries the"
          + " bound instance")
  void selectAndLockGroupFullMessageCarriesGroupSuffix() {
    register(service, CATEGORY, "pg-a", reg("8.4", 1));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    groupStore.create(CATEGORY, "pg-a", "alice", "alicepw");

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, "alice", null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_PLACEMENT_CONFLICT);
              assertThat(e.getMessage()).contains("pg-a").contains("cross-site migration");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: version-mismatched candidates are filtered pre-lock (never locked at all)")
  void selectAndLockVersionPrefilterSkipsMismatchedLock() {
    register(service, CATEGORY, "pg-a", reg("8.4"));
    register(service, CATEGORY, "pg-c", reg("9.1"));
    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(anyString(), anyString()))
        .thenAnswer(
            inv ->
                instanceStore.findByCategoryAndNameForUpdate(
                    inv.getArgument(0), inv.getArgument(1)));
    InstanceService overMockStore =
        new InstanceService(
            store,
            registry,
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-a");

    verify(store, never()).findByCategoryAndNameForUpdate(CATEGORY, "pg-c");
  }

  @Test
  @DisplayName("register with valid managementUrl -> SSRF guard passes it, probe succeeds")
  void registerWithValidManagementUrl() {
    InstanceRegistration withMgmt =
        new InstanceRegistration(
            "8.4",
            "jdbc:postgresql://localhost:15432/kailash",
            "http://localhost:18888",
            new SlotCredentials("kailash", "kailash", null),
            10,
            Map.of());

    InstanceDescriptor descriptor = register(service, CATEGORY, "pg-mgmt", withMgmt);
    assertThat(descriptor.name()).isEqualTo("pg-mgmt");
    assertThat(descriptor.healthy()).isTrue();
    assertThat(descriptor.managementUrl()).isEqualTo("http://localhost:18888");
  }

  @Test
  @DisplayName("register unknown category -> 404 CATEGORY_NOT_FOUND")
  void unknownCategory404() {
    assertThatThrownBy(() -> register(service, "ghost", "pg-1", reg("8.4")))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_NOT_FOUND));
  }

  @Test
  @DisplayName("register on instanceless category -> 400 INVALID_ARGUMENT")
  void instancelessCategoryRejected400() {
    SlotDriver instanceless = new StubDriver(List.of("8.*"), 16, false, false);
    InstanceService instancelessService =
        new InstanceService(
            instanceStore,
            new SlotDriverRegistry(List.of(instanceless)),
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));
    assertThatThrownBy(() -> register(instancelessService, CATEGORY, "pg-1", reg("8.4")))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
              assertThat(e.getMessage()).contains("instanceless");
            });
  }

  @Test
  @DisplayName("register without adminCredentials when driver requires -> 400 INVALID_ARGUMENT")
  void missingAdminCredentials400() {
    InstanceRegistration noCreds =
        new InstanceRegistration(
            "8.4", "jdbc:postgresql://localhost:15432/kailash", null, null, 10, Map.of());
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", noCreds))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
              assertThat(e.getMessage()).contains("adminCredentials");
            });
  }

  @Test
  @DisplayName("register version outside supported list -> 400 INSTANCE_VERSION_UNSUPPORTED")
  void versionMismatch400() {
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", reg("7.0")))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED));
  }

  @Test
  @DisplayName("register null version when driver is versioned -> 400 INVALID_ARGUMENT")
  void versionRequiredWhenDriverVersioned() {
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", reg(null)))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
  }

  @Test
  @DisplayName(
      "register endpoint resolving to link-local metadata -> 400 INVALID_ARGUMENT (SSRF EndpointGuard)")
  void metadataEndpointRejected400() {
    InstanceRegistration ssrf =
        new InstanceRegistration(
            "8.4",
            "jdbc:postgresql://169.254.169.254:5432/db",
            null,
            new SlotCredentials("kailash", "kailash", null),
            10,
            Map.of());
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", ssrf))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
              assertThat(e.getMessage()).contains("link-local");
            });
  }

  @Test
  @DisplayName(
      "register managementUrl resolving to link-local metadata -> 400 INVALID_ARGUMENT (SSRF EndpointGuard)")
  void metadataManagementUrlRejected400() {
    InstanceRegistration ssrf =
        new InstanceRegistration(
            "8.4",
            "jdbc:postgresql://localhost:15432/kailash",
            "http://169.254.169.254/latest/meta-data",
            new SlotCredentials("kailash", "kailash", null),
            10,
            Map.of());
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", ssrf))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
              assertThat(e.getMessage()).contains("link-local");
            });
  }

  @Test
  @DisplayName("register non-null version on versionless driver -> 400; null version passes")
  void versionlessDriverRejectsNonNullVersion() {
    SlotDriver versionless = new StubDriver(List.of(), 16);
    InstanceService versionlessService =
        new InstanceService(
            instanceStore,
            new SlotDriverRegistry(List.of(versionless)),
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));
    assertThatThrownBy(() -> register(versionlessService, CATEGORY, "pg-1", reg("8.4")))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED));

    assertThat(register(versionlessService, CATEGORY, "pg-1", reg(null)).name()).isEqualTo("pg-1");
  }

  @Test
  @DisplayName(
      "register capacity above driver maxCapacity -> 400 INVALID_ARGUMENT (message carries limit)")
  void registerRejectsCapacityAboveMax() {
    InstanceRegistration tooBig =
        new InstanceRegistration(
            "8.4",
            "jdbc:postgresql://localhost:15432/kailash",
            null,
            new SlotCredentials("kailash", "kailash", null),
            17,
            Map.of());
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", tooBig))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
              assertThat(e.getMessage()).contains("16");
            });

    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-1")).isEmpty();
  }

  @Test
  @DisplayName("register capacity=null -> 400 INVALID_ARGUMENT (bean validation fallback)")
  void registerRejectsMissingCapacity() {
    InstanceRegistration noCapacity =
        new InstanceRegistration(
            "8.4",
            "jdbc:postgresql://localhost:15432/kailash",
            null,
            new SlotCredentials("kailash", "kailash", null),
            null,
            Map.of());
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", noCapacity))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(KailashErrorCode.INVALID_ARGUMENT));
  }

  @Test
  @DisplayName("register probe down -> 400 INSTANCE_UNREACHABLE carrying probe detail")
  void unreachable400() {
    driver.probe = InstanceHealth.down("connection refused");
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", reg("8.4")))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_UNREACHABLE);
              assertThat(e.getMessage()).contains("connection refused");
            });

    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-1")).isEmpty();
  }

  @Test
  @DisplayName(
      "re-register with version change while slots active -> 409; same version re-register passes")
  void versionChangeWithActiveSlots409() {
    register(service, CATEGORY, "pg-1", reg("8.4"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-1"));
    assertThatThrownBy(() -> register(service, CATEGORY, "pg-1", reg("9.1")))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS));

    InstanceRegistration sameVersionNewEndpoint =
        new InstanceRegistration(
            "8.4",
            "jdbc:postgresql://localhost:15433/kailash",
            null,
            new SlotCredentials("kailash", "newpw", null),
            10,
            Map.of());
    assertThat(register(service, CATEGORY, "pg-1", sameVersionNewEndpoint).endpoint())
        .isEqualTo("jdbc:postgresql://localhost:15433/kailash");
  }

  @Test
  @DisplayName(
      "deregister: unknown -> 404 INSTANCE_NOT_FOUND; active slot -> 409; idle -> row deleted")
  void deregisterGuards() {

    assertThatThrownBy(() -> service.deregister(CATEGORY, "ghost"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_NOT_FOUND));

    register(service, CATEGORY, "pg-1", reg("8.4"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-1"));
    assertThatThrownBy(() -> service.deregister(CATEGORY, "pg-1"))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS));
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-1")).isPresent();

    slotRepository.findAll().forEach(slot -> slotRepository.deleteById(slot.getSlotId()));
    service.deregister(CATEGORY, "pg-1");
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-1")).isEmpty();
  }

  @Test
  @DisplayName(
      "selectAndLock: least-slots among healthy + version-matched; ties broken by name"
          + " (deterministic order)")
  void selectAndLockLeastUsedAmongHealthyAndVersionMatched() {
    register(service, CATEGORY, "pg-a", reg("8.4"));
    register(service, CATEGORY, "pg-b", reg("8.4"));
    register(service, CATEGORY, "pg-c", reg("9.1"));
    instanceStore.updateHealth(CATEGORY, "pg-b", false, Instant.now(), "refused", 3);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));

    for (int i = 0; i < 10; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-a");
    }

    assertThat(
            service
                .selectAndLock(CATEGORY, "9.*", null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-c");

    register(service, CATEGORY, "pg-d", reg("8.4"));
    for (int i = 0; i < 10; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-d");
    }

    slotRepository.save(fakeSlot(CATEGORY, "pg-d"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-d"));
    for (int i = 0; i < 20; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-a");
    }
  }

  @Test
  @DisplayName(
      "selectAndLock: skips full instance (cap=1, 1 slot) -> SLOT-1015 NO_CAPACITY, not 1010")
  void selectAndLockSkipsFullInstance() {
    register(service, CATEGORY, "pg-1", reg("8.4", 1));
    slotRepository.save(fakeSlot(CATEGORY, "pg-1"));

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));
  }

  @Test
  @DisplayName(
      "selectAndLock: full candidate skipped in the re-check loop -> next candidate with free"
          + " capacity chosen")
  void selectAndLockSkipsFullCandidateAndPicksNext() {
    register(service, CATEGORY, "pg-a", reg("8.4", 1));
    register(service, CATEGORY, "pg-b", reg("8.4", 10));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));

    assertThat(
            service
                .selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName(
      "selectAndLock: capacity re-check inside the lock overrides stale pre-read -> switches"
          + " candidate (concurrent fill during lock wait)")
  void selectAndLockInLockRecheckSwitchesCandidateOnConcurrentFill() {
    register(service, CATEGORY, "pg-a", reg("8.4", 1));
    register(service, CATEGORY, "pg-b", reg("8.4", 10));
    slotRepository.save(fakeSlot(CATEGORY, "pg-b"));

    InstanceService overMockStore =
        new InstanceService(
            storeWithConcurrentFill(CATEGORY, "pg-a"),
            registry,
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");

    assertThat(slotRepository.countByInstanceName(CATEGORY, "pg-a")).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "selectAndLock: snapshot-pinned instance flips unhealthy during lock wait -> explicit"
          + " INSTANCE_UNREACHABLE (400), never falls through to NO_CAPACITY")
  void selectAndLockPinnedInstanceFlipsUnhealthyInsideLock() {
    register(service, CATEGORY, "pg-a", reg("8.4", 10));

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              instanceStore.updateHealth(
                  CATEGORY, "pg-a", false, java.time.Instant.now(), "flipped during lock wait", 3);
              return instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
            });
    InstanceService overMockStore =
        new InstanceService(
            store,
            registry,
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));

    assertThatThrownBy(
            () ->
                overMockStore.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity("pg-a", null),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            com.wxcount.common.exception.BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_UNREACHABLE));
  }

  @Test
  @DisplayName(
      "selectAndLock: non-pinned instance flips unhealthy during lock wait -> continue to next"
          + " candidate (normal failover)")
  void selectAndLockNonPinnedFlipsUnhealthyInsideLockContinues() {
    register(service, CATEGORY, "pg-a", reg("8.4", 10));
    register(service, CATEGORY, "pg-b", reg("8.4", 10));

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              instanceStore.updateHealth(
                  CATEGORY, "pg-a", false, java.time.Instant.now(), "flipped during lock wait", 3);
              return instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
            });

    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"))
        .thenAnswer(inv -> instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"));
    InstanceService overMockStore =
        new InstanceService(
            store,
            registry,
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName(
      "selectAndLock: version re-check inside the lock overrides stale pre-read -> switches"
          + " candidate (version changed during lock wait)")
  void selectAndLockInLockRecheckSwitchesCandidateOnVersionChange() {
    register(service, CATEGORY, "pg-a", reg("8.4", 10));
    register(service, CATEGORY, "pg-b", reg("8.4", 10));

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              var locked = instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
              locked.ifPresent(e -> e.setVersion("9.1"));
              return locked;
            });

    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"))
        .thenAnswer(inv -> instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-b"));
    InstanceService overMockStore =
        new InstanceService(
            store,
            registry,
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));

    assertThat(
            overMockStore
                .selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName(
      "selectAndLock: snapshot-pinned instance fills up during lock wait -> NO_CAPACITY naming"
          + " the pinned instance")
  void selectAndLockPinnedInstanceFillsUpInsideLock() {
    register(service, CATEGORY, "pg-a", reg("8.4", 1));

    InstanceRepository store = mock(InstanceRepository.class);
    when(store.findByCategory(CATEGORY)).thenAnswer(inv -> instanceStore.findByCategory(CATEGORY));
    when(store.findByCategoryAndNameForUpdate(CATEGORY, "pg-a"))
        .thenAnswer(
            inv -> {

              slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
              return instanceStore.findByCategoryAndNameForUpdate(CATEGORY, "pg-a");
            });
    InstanceService overMockStore =
        new InstanceService(
            store,
            registry,
            slotRepository,
            groupStore,
            enablement,
            poolProperties,
            StubPlacementInputs.over(slotRepository));

    assertThatThrownBy(
            () ->
                overMockStore.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity("pg-a", null),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getMessage()).contains("snapshot-pinned instance pg-a full");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: LOCAL snapshot (agentId=null) with only AGENT-owned candidates -> 409"
          + " SNAPSHOT_AGENT_UNAVAILABLE")
  void selectAndLockLocalSnapshotAllAgentCandidatesRejected() {
    agentRow(CATEGORY, "pg-agent-a", "agent-a");
    agentRow(CATEGORY, "pg-agent-b", "agent-b");

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity(null, null),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE);
              assertThat(e.getMessage())
                  .contains("control-plane (LOCAL) instance")
                  .contains(CATEGORY);
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: AGENT snapshot with only LOCAL candidates -> 409 SNAPSHOT_AGENT_UNAVAILABLE"
          + " (mirror of the LOCAL-snapshot direction)")
  void selectAndLockAgentSnapshotAllLocalCandidatesRejected() {
    register(service, CATEGORY, "pg-local", reg("8.4"));

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity(null, "agent-a"),
                    PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE);
              assertThat(e.getMessage()).contains("agent agent-a").contains(CATEGORY);
            });
  }

  @Test
  @DisplayName("selectAndLock: picks least-used among candidates (cap=10, usage 2/1 -> the 1)")
  void selectAndLockPicksLeastUsedAmongCandidates() {
    register(service, CATEGORY, "pg-a", reg("8.4", 10));
    register(service, CATEGORY, "pg-b", reg("8.4", 10));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    String resourceOfB = slotRepository.save(fakeSlot(CATEGORY, "pg-b")).getResourceName();

    PlacedInstance placed =
        service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM);

    assertThat(placed.entity().getName()).isEqualTo("pg-b");

    assertThat(placed.existingResourceNames()).containsExactly(resourceOfB);
  }

  @Test
  @DisplayName(
      "selectAndLock: exclusive instance (cap=1) second acquire -> NO_CAPACITY (SLOT-1015),"
          + " not NO_AVAILABLE_INSTANCE")
  void selectAndLockExclusiveSecondAcquireRejected() {
    register(service, CATEGORY, "pg-1", reg("8.4", 1));
    slotRepository.save(fakeSlot(CATEGORY, "pg-1"));

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, "8.*", null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {

              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY);
              assertThat(e.getErrorCode().code()).isEqualTo("SLOT-1015");
            });
  }

  @Test
  @DisplayName(
      "selectAndLock: group affinity pins to the group's instance (beats least-slots);"
          + " pinned instance DOWN -> 409 GROUP_BOUND_UNAVAILABLE; unknown group -> normal"
          + " least-slots")
  void selectAndLockGroupAffinityPinsToGroupInstance() {

    register(service, CATEGORY, "pg-a", reg("8.4"));
    register(service, CATEGORY, "pg-b", reg("8.4"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));
    groupStore.create(CATEGORY, "pg-a", "alice", "alicepw");

    for (int i = 0; i < 10; i++) {
      assertThat(
              service
                  .selectAndLock(CATEGORY, null, "alice", null, PlacementIdentity.PLATFORM)
                  .entity()
                  .getName())
          .isEqualTo("pg-a");
    }

    instanceStore.updateHealth(CATEGORY, "pg-a", false, Instant.now(), "refused", 3);
    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, "alice", null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_PLACEMENT_CONFLICT);
              assertThat(e.getMessage()).contains("pg-a").contains("cross-site migration");
            });

    instanceStore.updateHealth(CATEGORY, "pg-a", true, Instant.now(), "back", 0);
    assertThat(
            service
                .selectAndLock(CATEGORY, null, "bob", null, PlacementIdentity.PLATFORM)
                .entity()
                .getName())
        .isEqualTo("pg-b");
  }

  @Test
  @DisplayName("selectAndLock with no eligible instance -> 503 NO_AVAILABLE_INSTANCE")
  void selectAndLockEmptyThrows503() {
    register(service, CATEGORY, "pg-a", reg("8.4"));
    instanceStore.updateHealth(CATEGORY, "pg-a", false, Instant.now(), "refused", 3);
    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_AVAILABLE_INSTANCE);
              assertThat(e.getMessage())
                  .contains(
                      " (see registered instances at GET /api/categories/"
                          + CATEGORY
                          + "/instances)");
            });
  }

  @Test
  @DisplayName("selectAndLock re-checks enabled inside the placement loop -> 400 CATEGORY_DISABLED")
  void selectAndLockDisabledCategory400() {
    register(service, CATEGORY, "pg-1", reg("8.4"));
    enablement.setEnabled(CATEGORY, false);

    assertThatThrownBy(
            () -> service.selectAndLock(CATEGORY, null, null, null, PlacementIdentity.PLATFORM))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_DISABLED));
  }

  @Test
  @DisplayName("list: unknown category -> 404; items carry live healthy + activeSlots + capacity")
  void listAssemblesLiveState() {
    assertThatThrownBy(() -> service.list("ghost"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.CATEGORY_NOT_FOUND));

    register(service, CATEGORY, "pg-a", reg("8.4", 5));
    register(service, CATEGORY, "pg-b", reg("8.4", 7));
    instanceStore.updateHealth(CATEGORY, "pg-b", false, Instant.now(), "refused", 3);
    slotRepository.save(fakeSlot(CATEGORY, "pg-a"));

    List<InstanceDescriptor> descriptors = service.list(CATEGORY);
    assertThat(descriptors).hasSize(2);
    InstanceDescriptor pgA =
        descriptors.stream().filter(d -> d.name().equals("pg-a")).findFirst().orElseThrow();
    InstanceDescriptor pgB =
        descriptors.stream().filter(d -> d.name().equals("pg-b")).findFirst().orElseThrow();
    assertThat(pgA.healthy()).isTrue();
    assertThat(pgA.activeSlots()).isEqualTo(1);
    assertThat(pgA.capacity()).isEqualTo(5);
    assertThat(pgB.healthy()).isFalse();
    assertThat(pgB.activeSlots()).isZero();
    assertThat(pgB.capacity()).isEqualTo(7);
  }

  @Test
  @DisplayName(
      "probeOnce: read-only sweep collects per-instance outcomes (N-strikes decided"
          + " healthy/failures), no column write")
  void probeOnceCollectsOutcomesWithoutWritingColumns() {
    directRow(CATEGORY, "pg-1");
    directRow(CATEGORY, "pg-2");
    driver.probeReturns("pg-1", InstanceHealth.up("stub reachable"));
    driver.probeReturns("pg-2", InstanceHealth.down("refused"));

    List<InstanceService.ProbeOutcome> outcomes = service.probeOnce();

    assertThat(outcomes).hasSize(2);
    InstanceService.ProbeOutcome up = outcomeOf(outcomes, "pg-1");
    InstanceService.ProbeOutcome down = outcomeOf(outcomes, "pg-2");
    assertThat(up.health().up()).isTrue();
    assertThat(up.health().detail()).isEqualTo("stub reachable");
    assertThat(down.health().up()).isFalse();
    assertThat(down.health().detail()).isEqualTo("refused");

    assertThat(up.wasHealthy()).isTrue();
    assertThat(down.wasHealthy()).isTrue();

    assertThat(up.healthy()).isTrue();
    assertThat(up.failures()).isZero();
    assertThat(down.healthy()).isTrue();
    assertThat(down.failures()).isOne();

    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-2").orElseThrow();
    assertThat(row.isHealthy()).isTrue();
    assertThat(row.getProbeFailures()).isZero();
    assertThat(row.getLastProbeAt()).isNull();
  }

  @Test
  @DisplayName(
      "probeOnce: AGENT instances skipped (health is heartbeat-owned), LOCAL sweep continues")
  void probeOnceSkipsAgentOriginInstances() {
    directRow(CATEGORY, "pg-agent");
    instanceStore
        .findByCategoryAndName(CATEGORY, "pg-agent")
        .orElseThrow()
        .setOrigin(InstanceEntity.ORIGIN_AGENT);
    directRow(CATEGORY, "pg-1");
    driver.probeReturns("pg-1", InstanceHealth.up("stub reachable"));

    List<InstanceService.ProbeOutcome> outcomes = service.probeOnce();

    assertThat(outcomes).hasSize(1);
    assertThat(outcomes.get(0).name()).isEqualTo("pg-1");
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-agent").orElseThrow().isHealthy())
        .isTrue();
    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
              assertThat(event.getFormattedMessage()).contains("pg-agent");
            });
  }

  @Test
  @DisplayName(
      "probeOnce: missing driver (plugin removed) -> skipped with debug log, sweep continues")
  void probeOnceSkipsMissingDriver() {
    directRow("ghost", "g-1");
    directRow(CATEGORY, "pg-1");
    driver.probeReturns("pg-1", InstanceHealth.down("refused"));

    assertThatCode(service::probeOnce).doesNotThrowAnyException();

    List<InstanceService.ProbeOutcome> outcomes = service.probeOnce();
    assertThat(outcomes).hasSize(1);
    assertThat(outcomes.get(0).name()).isEqualTo("pg-1");
    assertThat(instanceStore.findByCategoryAndName("ghost", "g-1").orElseThrow().isHealthy())
        .isTrue();
    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
              assertThat(event.getFormattedMessage()).contains("ghost");
            });
  }

  @Test
  @DisplayName(
      "probeOnce: probe exception treated as down (detail=message; null message falls back to"
          + " toString)")
  void probeOnceTreatsProbeExceptionAsDown() {
    directRow(CATEGORY, "pg-good");
    directRow(CATEGORY, "pg-bad");
    directRow(CATEGORY, "pg-npe");
    driver.probeReturns("pg-good", InstanceHealth.up("stub reachable"));
    driver.probeThrows("pg-bad");
    driver.probeThrowsNullMessage("pg-npe");

    assertThatCode(service::probeOnce).doesNotThrowAnyException();

    List<InstanceService.ProbeOutcome> outcomes = service.probeOnce();
    assertThat(outcomes).hasSize(3);
    assertThat(outcomeOf(outcomes, "pg-good").health().up()).isTrue();
    InstanceService.ProbeOutcome bad = outcomeOf(outcomes, "pg-bad");
    assertThat(bad.health().up()).isFalse();
    assertThat(bad.health().detail()).isEqualTo("probe exploded");
    InstanceService.ProbeOutcome npe = outcomeOf(outcomes, "pg-npe");
    assertThat(npe.health().up()).isFalse();
    assertThat(npe.health().detail()).isEqualTo("java.lang.NullPointerException");

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage()).contains("strike 1/3", "probe exploded");
            });
  }

  @Test
  @DisplayName(
      "probeOnce N-strikes: strikes 1-2 stay in placement (INFO), 3rd flips DOWN (WARN), one"
          + " success flips back UP and resets, still-down stays silent")
  void probeOnceStrikeAccumulatesUntilThresholdFlipsDown() {
    directRow(CATEGORY, "pg-1");
    driver.probeReturns("pg-1", InstanceHealth.down("refused"));

    for (int expectedStrike = 1; expectedStrike <= 2; expectedStrike++) {
      InstanceService.ProbeOutcome outcome = service.probeOnce().get(0);
      assertThat(outcome.wasHealthy())
          .as("below threshold no flip: wasHealthy always true")
          .isTrue();
      assertThat(outcome.healthy())
          .as("below threshold healthy stays true (the instance remains a placement candidate)")
          .isTrue();
      assertThat(outcome.failures()).isEqualTo(expectedStrike);
      assertThat(
              service.updateHealth(
                  CATEGORY,
                  "pg-1",
                  outcome.healthy(),
                  Instant.now(),
                  "refused",
                  outcome.failures()))
          .as("writing health returns the affected row count (row exists = 1)")
          .isOne();
    }
    assertThat(serviceLogEvents.list).hasSize(2);
    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("[instance-pool]", "postgresql/pg-1", "strike 1/3", "refused");
            });
    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage()).contains("strike 2/3");
            });

    InstanceService.ProbeOutcome flip = service.probeOnce().get(0);
    assertThat(flip.wasHealthy()).isTrue();
    assertThat(flip.healthy()).isFalse();
    assertThat(flip.failures()).isEqualTo(3);
    service.updateHealth(
        CATEGORY, "pg-1", flip.healthy(), Instant.now(), "refused", flip.failures());
    assertThat(serviceLogEvents.list).hasSize(3);
    ILoggingEvent down = serviceLogEvents.list.get(2);
    assertThat(down.getLevel()).isEqualTo(Level.WARN);
    assertThat(down.getFormattedMessage())
        .contains(
            "[instance-pool]",
            "postgresql/pg-1",
            "went DOWN",
            "refused",
            "3 consecutive probe failures",
            "threshold 3");

    driver.probeReturns("pg-1", InstanceHealth.up("recovered-ok"));
    InstanceService.ProbeOutcome back = service.probeOnce().get(0);
    assertThat(back.wasHealthy()).isFalse();
    assertThat(back.healthy()).isTrue();
    assertThat(back.failures()).isZero();
    assertThat(serviceLogEvents.list).hasSize(4);
    ILoggingEvent up = serviceLogEvents.list.get(3);
    assertThat(up.getLevel()).isEqualTo(Level.INFO);
    assertThat(up.getFormattedMessage())
        .contains("[instance-pool]", "postgresql/pg-1", "back UP", "recovered-ok");

    driver.probeReturns("pg-1", InstanceHealth.down("refused"));
    InstanceService.ProbeOutcome stillDown = service.probeOnce().get(0);
    assertThat(stillDown.wasHealthy()).isFalse();
    assertThat(stillDown.healthy()).isFalse();
    assertThat(stillDown.failures()).isEqualTo(4);
    assertThat(serviceLogEvents.list).hasSize(4);
  }

  @Test
  @DisplayName("probeOnce threshold=1: first failure flips DOWN immediately (legacy behavior)")
  void probeOnceThresholdOneFlipsOnFirstFailure() {
    InstancePoolProperties thresholdOne = new InstancePoolProperties();
    thresholdOne.setProbeFailureThreshold(1);
    InstanceService legacyService =
        new InstanceService(
            instanceStore,
            registry,
            slotRepository,
            groupStore,
            enablement,
            thresholdOne,
            StubPlacementInputs.over(slotRepository));
    directRow(CATEGORY, "pg-1");
    driver.probeReturns("pg-1", InstanceHealth.down("refused"));

    InstanceService.ProbeOutcome outcome = legacyService.probeOnce().get(0);

    assertThat(outcome.wasHealthy()).isTrue();
    assertThat(outcome.healthy())
        .as("threshold 1 = a single failure flips it (old behavior)")
        .isFalse();
    assertThat(outcome.failures()).isOne();
  }

  @Test
  @DisplayName(
      "orphan context reconciliation: discovered context outside slot ledger -> WARN with ids"
          + " and instance")
  void probeOnceOrphanContextsOutsideLedgerWarn() {
    directRow(CATEGORY, "pg-1");
    persistSlotOnInstance("CTX-LEDGERED");
    driver.probeReturns(
        "pg-1", InstanceHealth.up("stub reachable", Set.of("CTX-A", "CTX-LEDGERED", "CTX-B")));

    service.probeOnce();

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("CTX-A")
                  .contains("CTX-B")
                  .doesNotContain("CTX-LEDGERED");
            });
  }

  @Test
  @DisplayName("all discovered contexts ledgered: no orphan warning")
  void probeOnceLedgeredContextsNoWarning() {
    directRow(CATEGORY, "pg-1");
    persistSlotOnInstance("CTX-A", "CTX-B");
    driver.probeReturns("pg-1", InstanceHealth.up("stub reachable", Set.of("CTX-A", "CTX-B")));

    service.probeOnce();

    assertThat(serviceLogEvents.list)
        .noneSatisfy(
            event -> assertThat(event.getFormattedMessage()).contains("outside the slot ledger"));
  }

  @Test
  @DisplayName("down instance: no reconciliation (empty discovered set)")
  void probeOnceDownInstanceNoReconciliation() {
    directRow(CATEGORY, "pg-1");
    driver.probeReturns("pg-1", InstanceHealth.down("refused"));

    service.probeOnce();

    assertThat(serviceLogEvents.list)
        .noneSatisfy(
            event -> assertThat(event.getFormattedMessage()).contains("outside the slot ledger"));
  }

  @Test
  @DisplayName(
      "reconciliation skipped while an in-flight ALLOCATING slot row exists: no orphan WARN,"
          + " debug skip log instead")
  void probeOnceSkipsReconciliationWhileAcquireInFlight() {
    directRow(CATEGORY, "pg-1");
    SlotEntity inFlight = fakeSlot(CATEGORY, "pg-1");
    inFlight.setStatus(SlotStatus.ALLOCATING);
    inFlight.setResourceName(null);
    slotRepository.save(inFlight);
    driver.probeReturns("pg-1", InstanceHealth.up("stub reachable", Set.of("CTX-INFLIGHT")));

    service.probeOnce();

    assertThat(serviceLogEvents.list)
        .noneSatisfy(
            event -> assertThat(event.getFormattedMessage()).contains("outside the slot ledger"))
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("in-flight acquire/provision");
            });
  }

  @Test
  @DisplayName(
      "reconciliation still reports orphans when no transitional row exists (gate does not"
          + " swallow real orphans)")
  void probeOnceStillWarnsOrphansWithoutTransitionalRow() {
    directRow(CATEGORY, "pg-1");
    persistSlotOnInstance("CTX-LEDGERED");
    driver.probeReturns(
        "pg-1", InstanceHealth.up("stub reachable", Set.of("CTX-ORPHAN", "CTX-LEDGERED")));

    service.probeOnce();

    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("CTX-ORPHAN")
                  .doesNotContain("CTX-LEDGERED");
            });
  }

  @Test
  @DisplayName(
      "persistAgentInstance new row: all live columns + AGENT origin/agentId + tenant/site + optimistic health persisted")
  void persistAgentInstance_newRow_persistsAllColumns() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-agent-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        "http://agent:18888",
        5,
        "agent-1",
        "tenant-a",
        "site-main");

    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-agent-1").orElseThrow();
    assertThat(row.getCategory()).isEqualTo(CATEGORY);
    assertThat(row.getName()).isEqualTo("pg-agent-1");
    assertThat(row.getOrigin())
        .as("AGENT ownership lands in the column")
        .isEqualTo(InstanceEntity.ORIGIN_AGENT);
    assertThat(row.getAgentId()).isEqualTo("agent-1");
    assertThat(row.getTenantId())
        .as("the instance tenant inherits the registered agent account")
        .isEqualTo("tenant-a");
    assertThat(row.getSite())
        .as("the instance site inherits the registered agent's declaration")
        .isEqualTo("site-main");
    assertThat(row.getVersion()).isEqualTo("8.4");
    assertThat(row.getEndpoint()).isEqualTo("jdbc:postgresql://agent:15432/db");
    assertThat(row.getManagementUrl()).isEqualTo("http://agent:18888");
    assertThat(row.getCapacity()).isEqualTo(5);
    assertThat(row.isHealthy())
        .as("registered means a placement candidate (optimistic true)")
        .isTrue();
    assertThat(row.getProbeFailures()).isZero();
    assertThat(row.getRegisteredAt()).as("first registration fixes the value").isNotNull();
  }

  @Test
  @DisplayName(
      "persistAgentInstance over LOCAL row: adminCredentials/attributes cleared, registeredAt preserved")
  void persistAgentInstance_overLocalRow_clearsSecretsKeepsRegisteredAt() {
    register(service, CATEGORY, "pg-1", reg("8.4"));
    Instant localRegisteredAt =
        instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow().getRegisteredAt();

    service.persistAgentInstance(
        CATEGORY,
        "pg-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        "agent-1",
        "tenant-a",
        "site-main");

    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-1").orElseThrow();
    assertThat(row.getOrigin()).isEqualTo(InstanceEntity.ORIGIN_AGENT);
    assertThat(row.getTenantId())
        .as(
            "name collision over a LOCAL row (default tenant) -> ownership rewritten to the"
                + " registering agent's tenant (the later registration wins)")
        .isEqualTo("tenant-a");
    assertThat(row.getSite())
        .as("the site is likewise rewritten to the registering agent's declaration")
        .isEqualTo("site-main");
    assertThat(row.getAdminCredentials())
        .as("in AGENT form admin credentials are always NULL (a name collision clears them too)")
        .isNull();
    assertThat(row.getAttributes()).as("in AGENT form attributes are always NULL").isNull();
    assertThat(row.getRegisteredAt())
        .as("row identity preserved -- the registration time is not refreshed")
        .isEqualTo(localRegisteredAt);
  }

  @Test
  @DisplayName(
      "persistAgentInstance over DOWN AGENT row: healthy optimistically reset true, probeFailures zeroed")
  void persistAgentInstance_overDownAgentRow_resetsHealthAndFailures() {
    service.persistAgentInstance(
        CATEGORY,
        "pg-agent-1",
        "8.4",
        "jdbc:postgresql://agent:15432/db",
        null,
        5,
        "agent-1",
        null,
        null);
    instanceStore.updateHealth(CATEGORY, "pg-agent-1", false, Instant.now(), "heartbeat stale", 3);

    service.persistAgentInstance(
        CATEGORY,
        "pg-agent-1",
        "9.1",
        "jdbc:postgresql://agent:15433/db",
        null,
        5,
        "agent-1",
        null,
        null);

    InstanceEntity row = instanceStore.findByCategoryAndName(CATEGORY, "pg-agent-1").orElseThrow();
    assertThat(row.isHealthy())
        .as("re-registration means a placement candidate (optimistic reset)")
        .isTrue();
    assertThat(row.getProbeFailures())
        .as("re-registration zeroes the consecutive failure count")
        .isZero();
  }

  @Test
  @DisplayName("listAgentInstances: repository rows passed through")
  void listAgentInstances_passesThroughRepositoryRows() {
    InstanceEntity row = new InstanceEntity();
    row.setCategory(CATEGORY);
    row.setName("pg-agent-1");
    row.setOrigin(InstanceEntity.ORIGIN_AGENT);
    row.setAgentId("agent-1");
    when(instanceStore.findByOriginAndAgentId(InstanceEntity.ORIGIN_AGENT, "agent-1"))
        .thenReturn(List.of(row));

    assertThat(service.listAgentInstances("agent-1")).containsExactly(row);
  }

  @Test
  @DisplayName(
      "retireUnreportedInstance: missing row true; zero slots delete+true; active slots offline+false")
  void retireUnreportedInstance_threeBranches() {

    assertThat(service.retireUnreportedInstance(CATEGORY, "ghost", "agent-1")).isTrue();

    directRow(CATEGORY, "pg-idle");
    assertThat(service.retireUnreportedInstance(CATEGORY, "pg-idle", "agent-1")).isTrue();
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-idle"))
        .as("an unreported instance with zero active slots gets its row deleted")
        .isEmpty();

    directRow(CATEGORY, "pg-busy");
    slotRepository.save(fakeSlot(CATEGORY, "pg-busy"));
    assertThat(service.retireUnreportedInstance(CATEGORY, "pg-busy", "agent-1"))
        .as("an unreported instance with active slots is kept (marked offline)")
        .isFalse();
    verify(instanceStore)
        .updateAgentHealth(
            eq(CATEGORY),
            eq("pg-busy"),
            eq("agent-1"),
            eq(false),
            any(Instant.class),
            argThat(detail -> detail.startsWith(InstanceService.RETIRING_DETAIL_PREFIX)));
    assertThat(instanceStore.findByCategoryAndName(CATEGORY, "pg-busy")).isPresent();
  }

  @Test
  @DisplayName("updateAgentInstanceHealth (6-arg): repository affected-rows passed through")
  void updateAgentInstanceHealth_sixArg_passesThrough() {
    when(instanceStore.updateAgentHealth(
            eq(CATEGORY), eq("pg-1"), eq("agent-1"), eq(true), any(Instant.class), any()))
        .thenReturn(1);

    assertThat(
            service.updateAgentInstanceHealth(
                CATEGORY, "pg-1", "agent-1", true, Instant.now(), "agent report"))
        .isOne();
  }

  @Test
  @DisplayName("updateAgentInstanceHealth (7-arg stale-prefix form): affected-rows passed through")
  void updateAgentInstanceHealth_sevenArg_passesThrough() {
    when(instanceStore.updateAgentHealth(
            eq(CATEGORY),
            eq("pg-1"),
            eq("agent-1"),
            eq(true),
            any(Instant.class),
            any(),
            eq(InstanceService.STALE_DETAIL_PREFIX)))
        .thenReturn(1);

    assertThat(
            service.updateAgentInstanceHealth(
                CATEGORY,
                "pg-1",
                "agent-1",
                true,
                Instant.now(),
                "heartbeat recovered",
                InstanceService.STALE_DETAIL_PREFIX))
        .isOne();
  }

  @Test
  @DisplayName(
      "reconcileHeartbeatContexts: null/empty skip without ledger access; non-empty reconciles")
  void reconcileHeartbeatContexts_nullAndEmptySkip_nonEmptyReconciles() {
    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", null);
    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of());
    verify(instanceStore, never()).findByCategoryAndNameForUpdate(anyString(), anyString());
    verify(slotRepository, never())
        .existsByCategoryAndInstanceNameAndStatusIn(anyString(), anyString(), any());

    directRow(CATEGORY, "pg-1");
    service.reconcileHeartbeatContexts(CATEGORY, "pg-1", Set.of("CTX-ORPHAN"));
    assertThat(serviceLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("postgresql/pg-1")
                  .contains("CTX-ORPHAN");
            });
  }

  @Test
  @DisplayName(
      "findOrigin: AGENT row resolved with origin/agentId; null name and missing row empty")
  void findOrigin_resolvesOriginAndAgentId() {
    agentRow(CATEGORY, "pg-agent-1", "agent-1");

    Optional<InstanceService.InstanceOrigin> origin = service.findOrigin(CATEGORY, "pg-agent-1");
    assertThat(origin).isPresent();
    assertThat(origin.get().origin()).isEqualTo(InstanceEntity.ORIGIN_AGENT);
    assertThat(origin.get().agentId()).isEqualTo("agent-1");
    assertThat(origin.get().isAgent()).isTrue();

    assertThat(service.findOrigin(CATEGORY, null)).as("an instanceless slot is empty").isEmpty();
    assertThat(service.findOrigin(CATEGORY, "ghost")).as("a vanished row is empty").isEmpty();
  }

  @Test
  @DisplayName(
      "selectAndLock snapshot-pinned: unregistered pinned -> 404; unhealthy pinned -> 400 INSTANCE_UNREACHABLE")
  void selectAndLock_snapshotPinned_missingAndUnhealthy() {
    register(service, CATEGORY, "pg-a", reg("8.4"));

    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity("pg-x", null),
                    PlacementIdentity.PLATFORM))
        .as("an unregistered pinned instance -> an explicit 404, no reselection")
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_NOT_FOUND));

    instanceStore.updateHealth(CATEGORY, "pg-a", false, Instant.now(), "refused", 3);
    assertThatThrownBy(
            () ->
                service.selectAndLock(
                    CATEGORY,
                    null,
                    null,
                    new InstanceService.SnapshotAffinity("pg-a", null),
                    PlacementIdentity.PLATFORM))
        .as("an unhealthy pinned instance -> 400, no reselection")
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_UNREACHABLE));
  }

  @Test
  @DisplayName(
      "validateAgentInstance: valid passes; version/capacity/endpoint/managementUrl violations each 400")
  void validateAgentInstance_validationChain() {

    service.validateAgentInstance(
        CATEGORY, "pg-agent-1", "8.4", "jdbc:postgresql://agent:15432/db", null, 10);

    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY, "pg-agent-1", "7.0", "jdbc:postgresql://agent:15432/db", null, 10))
        .as("version mismatch")
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED));
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY, "pg-agent-1", "8.4", "jdbc:postgresql://agent:15432/db", null, 17))
        .as("capacity above the driver maximum")
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-agent-1",
                    "8.4",
                    "http://169.254.169.254/latest/meta-data",
                    null,
                    10))
        .as("endpoint in the link-local danger range (SSRF)")
        .isInstanceOfSatisfying(
            BadRequestException.class, e -> assertThat(e.getMessage()).contains("link-local"));
    assertThatThrownBy(
            () ->
                service.validateAgentInstance(
                    CATEGORY,
                    "pg-agent-1",
                    "8.4",
                    "jdbc:postgresql://agent:15432/db",
                    "http://169.254.169.254/latest/meta-data",
                    10))
        .as("managementUrl in the link-local danger range (the second SSRF gate)")
        .isInstanceOfSatisfying(
            BadRequestException.class, e -> assertThat(e.getMessage()).contains("link-local"));
  }

  private void directRow(String category, String name) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(category);
    entity.setName(name);
    entity.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    instanceStore.save(entity);
  }

  private void agentRow(String category, String name, String agentId) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(category);
    entity.setName(name);
    entity.setOrigin(InstanceEntity.ORIGIN_AGENT);
    entity.setAgentId(agentId);
    entity.setEndpoint("jdbc:postgresql://agent:15432/kailash");
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    entity.setHealthy(true);
    instanceStore.save(entity);
  }

  private static InstanceService.ProbeOutcome outcomeOf(
      List<InstanceService.ProbeOutcome> outcomes, String name) {
    return outcomes.stream()
        .filter(outcome -> outcome.name().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private void persistSlotOnInstance(String... resourceNames) {
    for (String resourceName : resourceNames) {
      SlotEntity slot = fakeSlot(CATEGORY, "pg-1");
      slot.setSlotId("slot-" + resourceName);
      slot.setResourceName(resourceName);
      slotRepository.save(slot);
    }
  }

  private InstanceRepository storeWithConcurrentFill(String category, String concurrentlyFilled) {
    InstanceRepository store = mock(InstanceRepository.class);

    when(store.findByCategory(category)).thenAnswer(inv -> instanceStore.findByCategory(category));
    when(store.findByCategoryAndName(category, concurrentlyFilled))
        .thenAnswer(inv -> instanceStore.findByCategoryAndName(category, concurrentlyFilled));
    when(store.findByCategoryAndNameForUpdate(category, concurrentlyFilled))
        .thenAnswer(
            inv -> {
              slotRepository.save(fakeSlot(category, concurrentlyFilled));
              return instanceStore.findByCategoryAndName(category, concurrentlyFilled);
            });

    instanceStore.findByCategory(category).stream()
        .map(InstanceEntity::getName)
        .filter(name -> !name.equals(concurrentlyFilled))
        .forEach(
            name -> {
              when(store.findByCategoryAndName(category, name))
                  .thenAnswer(inv -> instanceStore.findByCategoryAndName(category, name));
              when(store.findByCategoryAndNameForUpdate(category, name))
                  .thenAnswer(inv -> instanceStore.findByCategoryAndName(category, name));
            });
    return store;
  }

  private static InstanceDescriptor register(
      InstanceService target, String category, String name, InstanceRegistration registration) {
    InstanceService.RegistrationPlan plan = target.validateAndProbe(category, name, registration);
    return target.persistRegistration(category, name, registration, plan.existing());
  }

  private static InstanceRegistration reg(String version) {
    return reg(version, 10);
  }

  private static InstanceRegistration reg(String version, int capacity) {
    return new InstanceRegistration(
        version,
        "jdbc:postgresql://localhost:15432/kailash",
        null,
        new SlotCredentials("kailash", "kailash", null),
        capacity,
        Map.of());
  }

  private static SlotEntity fakeSlot(String category, String instanceName) {
    SlotEntity entity = new SlotEntity();
    entity.setSlotId("slot-" + UUID.randomUUID());
    entity.setCategory(category);
    entity.setResourceName("kg-" + Integer.toHexString(ThreadLocalRandom.current().nextInt()));
    entity.setEndpoint("jdbc:postgresql://localhost:15432/kailash");
    entity.setStatus(SlotStatus.PROVISIONED);
    entity.setCreatedAt(Instant.now());
    entity.setExpiresAt(Instant.now().plusSeconds(3600));
    entity.setInstanceName(instanceName);
    return entity;
  }

  private static final class StubDriver implements SlotDriver {

    private final List<String> versions;
    private final int maxCapacity;
    private final boolean requiresAdmin;
    private final boolean requiresInstances;

    private InstanceHealth probe = InstanceHealth.up("stub reachable");

    private final Map<String, InstanceHealth> probeResults = new HashMap<>();

    private final Set<String> exploding = new HashSet<>();

    private final Set<String> explodingNullMessage = new HashSet<>();

    StubDriver(List<String> versions, int maxCapacity) {
      this(versions, maxCapacity, true, true);
    }

    StubDriver(
        List<String> versions, int maxCapacity, boolean requiresAdmin, boolean requiresInstances) {
      this.versions = versions;
      this.maxCapacity = maxCapacity;
      this.requiresAdmin = requiresAdmin;
      this.requiresInstances = requiresInstances;
    }

    void probeReturns(String name, InstanceHealth health) {
      probeResults.put(name, health);
    }

    void probeThrows(String name) {
      exploding.add(name);
    }

    void probeThrowsNullMessage(String name) {
      explodingNullMessage.add(name);
    }

    @Override
    public String categoryId() {
      return CATEGORY;
    }

    @Override
    public List<String> supportedVersions() {
      return versions;
    }

    @Override
    public boolean requiresInstances() {
      return requiresInstances;
    }

    @Override
    public boolean requiresAdminCredentials() {
      return requiresAdmin;
    }

    @Override
    public int maxCapacity() {
      return maxCapacity;
    }

    @Override
    public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      if (exploding.contains(instance.name())) {
        throw new IllegalStateException("probe exploded");
      }
      if (explodingNullMessage.contains(instance.name())) {
        throw new NullPointerException();
      }
      return probeResults.getOrDefault(instance.name(), probe);
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      throw new UnsupportedOperationException("stub driver: acquire not used in this test");
    }

    @Override
    public AcquireResult acquireWithSnapshot(
        ShellRequest req, SeedPayload payload, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: acquireWithSnapshot not used in this test");
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreSameNamespace not used in this test");
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreSameNamespace not used in this test");
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreCrossNamespace not used in this test");
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException(
          "stub driver: restoreCrossNamespace not used in this test");
    }

    @Override
    public java.util.OptionalInt pickResourceSlot(
        java.util.Collection<String> existingResourceNames) {
      return java.util.OptionalInt.empty();
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      throw new UnsupportedOperationException("stub driver: provision not used in this test");
    }

    @Override
    public void deprovision(ShellRequest req) {
      throw new UnsupportedOperationException("stub driver: deprovision not used in this test");
    }

    @Override
    public String snapshot(ShellRequest req) {
      throw new UnsupportedOperationException("stub driver: snapshot not used in this test");
    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      throw new UnsupportedOperationException("stub driver: probeHealth not used in this test");
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      throw new UnsupportedOperationException("stub driver: probeLogs not used in this test");
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      throw new UnsupportedOperationException("stub driver: probeStats not used in this test");
    }
  }
}
