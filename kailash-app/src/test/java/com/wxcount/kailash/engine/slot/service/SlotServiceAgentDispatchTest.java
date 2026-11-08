/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SlotDriverRegistry;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.StubPlacementInputs;
import com.wxcount.kailash.engine.slot.EngineTestSeedPayload;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.EngineTestSpecModule;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.InstanceService.InstanceOrigin;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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

class SlotServiceAgentDispatchTest {

  private static final String CATEGORY = "engine-test";
  private static final String INSTANCE_NAME = "agent-pg-1";
  private static final String AGENT_ID = "agent-1";

  private SlotDriverRegistry registry;
  private SlotRepository slotStore;
  private SnapshotRepository snapshotStore;
  private SnapshotStore payloadStore;
  private SlotDriver driver;
  private InstanceService instanceService;
  private AgentOperationService agentOperationService;
  private SnapshotQuotaGuard quotaGuard;
  private InstanceRepository assemblerInstanceStore;
  private SlotService service;

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder()
            .registerSubtypes(EngineTestSlotSpec.class, EngineTestSeedSpec.class)
            .build());
  }

  @AfterEach
  void tearDownAuth() {
    AuthContext.clear();
  }

  @BeforeEach
  void setUp() {

    AuthContext.set("u2", "it-runner", UserRole.USER);
    registry = mock(SlotDriverRegistry.class);
    slotStore = LoopbackRepositories.slotRepository();
    snapshotStore = LoopbackRepositories.snapshotRepository();
    payloadStore = mock(SnapshotStore.class);
    driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(CATEGORY);
    when(registry.get(CATEGORY)).thenReturn(driver);
    instanceService = mock(InstanceService.class);
    agentOperationService = mock(AgentOperationService.class);
    quotaGuard = mock(SnapshotQuotaGuard.class);
    assemblerInstanceStore = mock(InstanceRepository.class);
    service =
        new SlotService(
            registry,
            new SpecModuleRegistry(List.of(new EngineTestSpecModule())),
            slotStore,
            snapshotStore,
            payloadStore,
            enabledEnablement(),
            new SlotTimeoutProperties(),
            instanceService,
            assemblerInstanceStore,
            new MockEnvironment(),
            mock(AuditService.class),
            agentOperationService,
            fixedProvider(null),
            quotaGuard,
            StubPlacementInputs.affinityService());
  }

  private static CategoryEnablement enabledEnablement() {
    return new CategoryEnablement(
        new MockEnvironment().withProperty("kailash.plugin.engine-test.enabled", "true"),
        LoopbackRepositories.categoryEnablementRepository());
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RelayLifecycle> fixedProvider(RelayLifecycle value) {
    ObjectProvider<RelayLifecycle> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(value);
    return provider;
  }

  private SlotEntity agentSlot() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("slot-agent-1");
    slot.setCategory(CATEGORY);
    slot.setOwner("u2");
    slot.setResourceName("idx-agent");
    slot.setSpec(new EngineTestSlotSpec("idx-agent", null));
    slot.setCredentials(new SlotCredentials("slot-u", "slot-p", null));
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setInstanceName(INSTANCE_NAME);
    slot.setCreatedAt(Instant.now());
    slot.setExpiresAt(slot.getCreatedAt().plusSeconds(3600));
    slotStore.save(slot);
    return slot;
  }

  private void stubAgentOrigin() {
    when(instanceService.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin("AGENT", AGENT_ID)));

    InstanceEntity row = new InstanceEntity();
    row.setCategory(CATEGORY);
    row.setName(INSTANCE_NAME);
    row.setEndpoint("http://agent-pg-1:15432/kailash");
    row.setCapacity(10);
    when(instanceService.findInstance(CATEGORY, INSTANCE_NAME)).thenReturn(Optional.of(row));
  }

  private JsonNode capturedPayload() {
    ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
    verify(agentOperationService)
        .executeAndAwait(anyString(), anyString(), anyString(), anyString(), captor.capture());
    return KailashMetaJson.mapper().readTree(captor.getValue());
  }

  @Test
  @DisplayName(
      "driverAcquire AGENT: ACQUIRE dispatched with payload, result JSON parsed and written back")
  void driverAcquire_agent_dispatchesAndWritesBack() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    when(agentOperationService.executeAndAwait(
            eq("ACQUIRE"), eq("slot-agent-1"), eq(AGENT_ID), eq(INSTANCE_NAME), anyString()))
        .thenAnswer(
            inv ->
                KailashMetaJson.mapper()
                    .writeValueAsString(
                        new AcquireResult(
                            new SlotCredentials("slot-u", "slot-p", null),
                            "agent-renamed",
                            "http://agent-ep",
                            "http://agent-mgmt",
                            "kg_agent")));

    AcquireResult out = service.driverAcquire(slot, null);

    assertThat(out.resourceName()).isEqualTo("agent-renamed");
    assertThat(out.credentials()).isEqualTo(new SlotCredentials("slot-u", "slot-p", null));

    assertThat(slot.getResourceName()).isEqualTo("agent-renamed");
    assertThat(slot.getChannelPrefix()).isEqualTo("kg_agent");
    assertThat(slot.getEndpoint()).isEqualTo("http://agent-ep");
    assertThat(slot.getManagementUrl()).isEqualTo("http://agent-mgmt");

    verify(driver, never()).acquire(any(ShellRequest.class));

    JsonNode payload = capturedPayload();
    assertThat(payload.get("category").asString()).isEqualTo(CATEGORY);
    assertThat(payload.get("spec")).isNotNull();
    assertThat(payload.get("spec").get("resourceName").asString()).isEqualTo("idx-agent");
    assertThat(payload.get("resourceName").asString()).isEqualTo("idx-agent");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("slot-u");
    assertThat(payload.has("snapshotRef"))
        .as("a bare acquire's payload carries no snapshotRef")
        .isFalse();
  }

  @Test
  @DisplayName("driverAcquire AGENT with snapshotRef: payload carries snapshotRef")
  void driverAcquire_agentWithSnapshotRef_payloadCarriesRef() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    when(agentOperationService.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenAnswer(
            inv ->
                KailashMetaJson.mapper()
                    .writeValueAsString(new AcquireResult(null, "agent-renamed")));

    service.driverAcquire(slot, "snap-ref-9");

    assertThat(capturedPayload().get("snapshotRef").asString()).isEqualTo("snap-ref-9");
  }

  @Test
  @DisplayName("driverAcquire AGENT null spec/credentials: payload omits spec and slotUsername")
  void driverAcquire_agentNullSpecAndCredentials_payloadOmitsBoth() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    slot.setSpec(null);
    slot.setCredentials(null);
    when(agentOperationService.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenAnswer(
            inv ->
                KailashMetaJson.mapper()
                    .writeValueAsString(new AcquireResult(null, "agent-renamed")));

    assertThatCode(() -> service.driverAcquire(slot, null)).doesNotThrowAnyException();

    JsonNode payload = capturedPayload();
    assertThat(payload.get("category").asString()).isEqualTo(CATEGORY);
    assertThat(payload.has("spec"))
        .as("a row with an empty spec column writes no spec key")
        .isFalse();
    assertThat(payload.has("slotUsername"))
        .as("a row with unsettled credentials writes no slotUsername key")
        .isFalse();
  }

  @Test
  @DisplayName("driverAcquire AGENT result without credentials: write-back null, no throw")
  void driverAcquire_agentResultNullCredentials_writeBackNull() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    when(agentOperationService.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenAnswer(
            inv ->
                KailashMetaJson.mapper()
                    .writeValueAsString(new AcquireResult(null, "agent-renamed")));

    AcquireResult out = service.driverAcquire(slot, null);

    assertThat(out.credentials()).isNull();
    assertThat(slot.getCredentials()).isNull();
    assertThat(slot.getResourceName()).isEqualTo("agent-renamed");
  }

  @Test
  @DisplayName("driverProvision AGENT: PROVISION dispatched with seed tree and slotPassword")
  void driverProvision_agent_dispatchesWithSeedAndSlotPassword() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    EngineTestSeedSpec seed = new EngineTestSeedSpec(false);

    service.driverProvision(slot, seed);

    JsonNode payload = capturedPayload();
    assertThat(payload.get("seed")).isNotNull();
    assertThat(payload.get("seed").get("empty").asBoolean()).isFalse();
    assertThat(payload.get("slotPassword").asString()).isEqualTo("slot-p");
    assertThat(payload.has("slotToken")).as("the password group writes no slotToken").isFalse();
    verify(driver, never()).provision(any(SeedRequest.class), any());
  }

  @Test
  @DisplayName("driverProvision AGENT null seed: no dispatch (no-op)")
  void driverProvision_agentNullSeed_noDispatch() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();

    service.driverProvision(slot, null);

    verify(agentOperationService, never())
        .executeAndAwait(anyString(), anyString(), anyString(), anyString(), anyString());
  }

  @Test
  @DisplayName(
      "driverProvision AGENT token credentials: payload carries slotToken, not slotPassword")
  void driverProvision_agentTokenCredentials_payloadCarriesToken() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    slot.setCredentials(new SlotCredentials(null, null, "tok-123"));

    service.driverProvision(slot, new EngineTestSeedSpec(false));

    JsonNode payload = capturedPayload();
    assertThat(payload.get("slotToken").asString()).isEqualTo("tok-123");
    assertThat(payload.has("slotPassword")).as("the token group writes no slotPassword").isFalse();
  }

  @Test
  @DisplayName("driverProvision AGENT no credentials: no slotPassword/slotToken keys")
  void driverProvision_agentNoCredentials_noSecretKeys() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    slot.setCredentials(null);

    service.driverProvision(slot, new EngineTestSeedSpec(false));

    JsonNode payload = capturedPayload();
    assertThat(payload.has("slotPassword")).isFalse();
    assertThat(payload.has("slotToken")).isFalse();
    assertThat(payload.has("slotUsername")).isFalse();
  }

  @Test
  @DisplayName("driverDeprovision AGENT: DEPROVISION dispatched, local driver untouched")
  void driverDeprovision_agent_dispatches() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();

    service.driverDeprovision(slot);

    JsonNode payload = capturedPayload();
    assertThat(payload.get("resourceName").asString()).isEqualTo("idx-agent");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("slot-u");
    verify(driver, never()).deprovision(any(ShellRequest.class));
  }

  @Test
  @DisplayName(
      "driverDeprovision AGENT with null/blank agentId: IllegalStateException, no dispatch")
  void driverDeprovision_agentWithoutAgentId_failsFast() {
    SlotEntity slot = agentSlot();
    when(instanceService.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin("AGENT", null)));
    assertThatThrownBy(() -> service.driverDeprovision(slot))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("has no agentId")
        .hasMessageContaining("DEPROVISION");
    verify(agentOperationService, never())
        .executeAndAwait(anyString(), anyString(), anyString(), anyString(), anyString());

    when(instanceService.findOrigin(CATEGORY, INSTANCE_NAME))
        .thenReturn(Optional.of(new InstanceOrigin("AGENT", "  ")));
    assertThatThrownBy(() -> service.driverDeprovision(slot))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("has no agentId");
  }

  @Test
  @DisplayName("driverSnapshot AGENT: SNAPSHOT dispatched, string snapshotRef returned")
  void driverSnapshot_agent_returnsRefFromResultJson() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    when(agentOperationService.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"snapshotRef\":\"agent-ref-1\"}");

    SlotService.SnapshotOutcome outcome = service.driverSnapshot(slot);

    assertThat(outcome.ref()).isEqualTo("agent-ref-1");
    assertThat(outcome.sizeBytes())
        .as("an old report without a sizeBytes key -> NULL semantics")
        .isNull();
    verify(driver, never()).snapshot(any(ShellRequest.class));
  }

  @Test
  @DisplayName("driverSnapshot AGENT result missing snapshotRef: IllegalStateException")
  void driverSnapshot_agentResultMissingRef_failsFast() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    when(agentOperationService.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"other\":\"x\"}");

    assertThatThrownBy(() -> service.driverSnapshot(slot))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("missing string snapshotRef");
  }

  @Test
  @DisplayName("driverSnapshot AGENT result non-string snapshotRef: IllegalStateException")
  void driverSnapshot_agentResultNonStringRef_failsFast() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    when(agentOperationService.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"snapshotRef\":123}");

    assertThatThrownBy(() -> service.driverSnapshot(slot))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("missing string snapshotRef");
  }

  @Test
  @DisplayName("driverRestore AGENT: RESTORE dispatched with snapshotRef and slotPassword")
  void driverRestore_agent_dispatchesWithRefAndSecret() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();

    service.driverRestore(slot, "snap-ref-7");

    JsonNode payload = capturedPayload();
    assertThat(payload.get("snapshotRef").asString()).isEqualTo("snap-ref-7");
    assertThat(payload.get("slotPassword").asString()).isEqualTo("slot-p");
    verify(driver, never()).restoreSameNamespace(any(ShellRequest.class), anyString());
    verify(driver, never()).restoreSameNamespace(any(SeedRequest.class), anyString());
  }

  @Test
  @DisplayName("origin empty (instanceless): all five legs fall back to in-process driver")
  void originEmpty_fallsBackToLocalDriver() {
    when(instanceService.findOrigin(anyString(), anyString())).thenReturn(Optional.empty());
    SlotEntity slot = agentSlot();
    slot.setInstanceName(null);
    when(driver.snapshot(any(ShellRequest.class))).thenReturn("local-ref-1");

    service.driverDeprovision(slot);
    verify(driver)
        .deprovision(
            argThat(
                req ->
                    req != null
                        && req.spec() != null
                        && "slot-u".equals(req.slotUsername())
                        && "idx-agent".equals(req.resourceName())));

    assertThat(service.driverSnapshot(slot).ref()).isEqualTo("local-ref-1");

    service.driverRestore(slot, "local-ref-2");
    verify(driver).restoreSameNamespace(any(ShellRequest.class), eq("local-ref-2"));
    verify(driver).restoreSameNamespace(any(SeedRequest.class), eq("local-ref-2"));

    service.driverProvision(slot, new EngineTestSeedSpec(false));
    verify(driver)
        .provision(any(SeedRequest.class), argThat(p -> p instanceof EngineTestSeedPayload));

    verify(agentOperationService, never())
        .executeAndAwait(anyString(), anyString(), anyString(), anyString(), anyString());
  }

  @Test
  @DisplayName("driverDeprovision LOCAL null spec: empty ShellSpec (non-null) reaches driver")
  void driverDeprovision_localNullSpec_emptyShellSpecNotNull() {
    when(instanceService.findOrigin(anyString(), anyString())).thenReturn(Optional.empty());
    SlotEntity slot = agentSlot();
    slot.setInstanceName(null);
    slot.setSpec(null);

    service.driverDeprovision(slot);

    verify(driver).deprovision(argThat(req -> req != null && req.spec() != null));
  }

  @Test
  @DisplayName(
      "driverAcquire LOCAL bound instance view missing: IllegalStateException (no fallback)")
  void driverAcquire_localBoundInstanceMissing_failsFast() {
    when(instanceService.findOrigin(anyString(), anyString())).thenReturn(Optional.empty());
    when(instanceService.findInstance(anyString(), anyString())).thenReturn(Optional.empty());
    InstanceEntity row = new InstanceEntity();
    row.setCategory(CATEGORY);
    row.setName("ghost-inst");
    row.setCapacity(10);
    when(assemblerInstanceStore.findByCategoryAndName(CATEGORY, "ghost-inst"))
        .thenReturn(Optional.of(row));
    SlotEntity slot = agentSlot();
    slot.setInstanceName("ghost-inst");
    when(driver.acquire(any(ShellRequest.class)))
        .thenAnswer(
            inv -> new AcquireResult(null, inv.getArgument(0, ShellRequest.class).resourceName()));

    assertThatThrownBy(() -> service.driverAcquire(slot, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("bound instance row missing")
        .hasMessageContaining("ghost-inst");
  }

  @Test
  @DisplayName("agentIdOf: AGENT row -> agentId; LOCAL/instanceless -> null")
  void agentIdOf_resolvesByOrigin() {
    stubAgentOrigin();
    assertThat(service.agentIdOf(agentSlot())).isEqualTo(AGENT_ID);

    when(instanceService.findOrigin(anyString(), anyString())).thenReturn(Optional.empty());
    assertThat(service.agentIdOf(agentSlot())).isNull();
  }

  @Test
  @DisplayName(
      "claimSnapshotting: quota guard invoked, baseline autoDelete + sourceInstanceName persisted")
  void claimSnapshotting_recordsQuotaAndProvenance() {
    SlotEntity slot = agentSlot();
    slot.setStatus(SlotStatus.PROVISIONED);
    when(slotStore.claimTransition(anyString(), any(), any(), any(Instant.class))).thenReturn(1);

    SnapshotEntity snap = service.claimSnapshotting(slot, true);

    verify(quotaGuard).checkQuotaOnCreate("u2");
    assertThat(snap.isAutoDeleteOnRelease())
        .as("the baseline-snapshot opt-in flag lands in the row")
        .isTrue();
    assertThat(snap.getSourceInstanceName())
        .as("the source instance name lands in the row")
        .isEqualTo(INSTANCE_NAME);
    assertThat(snap.getOwner()).isEqualTo("u2");
    assertThat(snap.getCategory()).isEqualTo(CATEGORY);
    assertThat(snap.getSlotId()).isEqualTo("slot-agent-1");
  }

  @Test
  @DisplayName(
      "finalizeSnapshot AGENT slot: snapshotRef + agentId backfilled, prev status reinstated")
  void finalizeSnapshot_agentSlot_backfillsRefAndAgentId() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    slot.setStatus(SlotStatus.SNAPSHOTTING);
    slot.setPrevStatus(SlotStatus.PROVISIONED);
    when(slotStore.findBySlotIdForUpdate("slot-agent-1")).thenReturn(Optional.of(slot));
    SnapshotEntity pending = new SnapshotEntity();
    pending.setSnapshotId("snap-9");
    pending.setSlotId("slot-agent-1");
    snapshotStore.save(pending);
    when(payloadStore.size("agent-ref-1")).thenReturn(42L);

    SnapshotEntity finalized =
        service.finalizeSnapshot("slot-agent-1", "snap-9", "agent-ref-1", null, 0L);

    assertThat(finalized.getSnapshotRef()).isEqualTo("agent-ref-1");
    assertThat(finalized.getAgentId())
        .as("the snapshot record of an AGENT slot belongs to the agent")
        .isEqualTo(AGENT_ID);
    assertThat(finalized.getSizeBytes()).isEqualTo(42L);
    assertThat(slot.getStatus()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(slot.getPrevStatus()).isNull();
  }

  @Test
  @DisplayName("finalizeSnapshot LOCAL slot: agentId stays null")
  void finalizeSnapshot_localSlot_agentIdNull() {
    when(instanceService.findOrigin(anyString(), anyString())).thenReturn(Optional.empty());
    SlotEntity slot = agentSlot();
    slot.setInstanceName(null);
    slot.setStatus(SlotStatus.SNAPSHOTTING);
    slot.setPrevStatus(SlotStatus.ALLOCATED);
    when(slotStore.findBySlotIdForUpdate("slot-agent-1")).thenReturn(Optional.of(slot));
    SnapshotEntity pending = new SnapshotEntity();
    pending.setSnapshotId("snap-8");
    pending.setSlotId("slot-agent-1");
    snapshotStore.save(pending);
    when(payloadStore.size("local-ref-1")).thenReturn(7L);

    SnapshotEntity finalized =
        service.finalizeSnapshot("slot-agent-1", "snap-8", "local-ref-1", null, 0L);

    assertThat(finalized.getAgentId()).isNull();
    assertThat(slot.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
  }

  @Test
  @DisplayName("finalizeAcquire: stale prevStatus cleared to null (non-transitional invariant)")
  void finalizeAcquire_clearsStalePrevStatus() {
    stubAgentOrigin();
    SlotEntity slot = agentSlot();
    slot.setStatus(SlotStatus.ALLOCATING);
    slot.setPrevStatus(SlotStatus.ALLOCATED);
    when(slotStore.findBySlotIdForUpdate("slot-agent-1")).thenReturn(Optional.of(slot));
    AcquireResult out = new AcquireResult(null, "final-name");

    SlotEntity finalized =
        service.finalizeAcquire("slot-agent-1", out, false, null, 0L, PlacementIdentity.PLATFORM);

    assertThat(finalized.getPrevStatus()).as("non-transitional prevStatus is always null").isNull();
    assertThat(finalized.getStatus()).isEqualTo(SlotStatus.ALLOCATED);
    assertThat(finalized.getResourceName()).isEqualTo("final-name");
  }

  @Test
  @DisplayName("findCompletedSnapshotRefsByAgent: repository refs passed through")
  void findCompletedSnapshotRefsByAgent_passesThroughRepositoryRefs() {
    when(snapshotStore.findRefsByAgentId(AGENT_ID)).thenReturn(List.of("ref-a", "ref-b"));

    assertThat(service.findCompletedSnapshotRefsByAgent(AGENT_ID))
        .containsExactly("ref-a", "ref-b");
  }

  @Test
  @DisplayName(
      "deleteSnapshot with active tx: registers afterCommit synchronization, defers delete")
  void deleteSnapshot_withActiveTx_registersAfterCommitSynchronization() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-1");
    snap.setSnapshotRef("ref-del-1");
    snapshotStore.save(snap);
    TransactionSynchronizationManager.initSynchronization();
    try {
      service.deleteSnapshot(snap);

      assertThat(TransactionSynchronizationManager.getSynchronizations())
          .as("the payload delete is attached to an afterCommit synchronizer")
          .hasSize(1);
      assertThat(snapshotStore.findById("snap-del-1"))
          .as("the snapshot row is deleted immediately")
          .isEmpty();
      verify(payloadStore, never()).delete("ref-del-1");
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  @DisplayName("deleteSnapshot PENDING row (ref null): row deleted, no payload synchronization")
  void deleteSnapshot_pendingRow_noPayloadDeletion() {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId("snap-del-2");
    snap.setSnapshotRef(null);
    snapshotStore.save(snap);

    service.deleteSnapshot(snap);

    assertThat(snapshotStore.findById("snap-del-2")).isEmpty();
    verify(payloadStore, never()).delete(anyString());
  }

  @Test
  @DisplayName("findSnapshotOrThrow missing: NotFoundException(SNAPSHOT_NOT_FOUND)")
  void findSnapshotOrThrow_missing_throwsNotFound() {
    assertThatThrownBy(() -> service.findSnapshotOrThrow("no-such-snap"))
        .isInstanceOf(NotFoundException.class);
  }
}
