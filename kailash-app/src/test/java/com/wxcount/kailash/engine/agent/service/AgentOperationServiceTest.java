/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import static com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentOperationServiceTest {

  private static final String AGENT_A = "agent-a";
  private static final String AGENT_B = "agent-b";
  private static final String INSTANCE = "pg-a";
  private static final String SLOT_ID = "slot-1";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final Map<String, OperationEntity> operations = new ConcurrentHashMap<>();
  private final AtomicInteger ids = new AtomicInteger();
  private final ExecutorService executor = Executors.newSingleThreadExecutor();

  private OperationRepository repository;
  private AgentOperationProperties properties;
  private AuditService auditService;
  private AgentOperationService service;

  @BeforeEach
  void setUp() {
    repository = mock(OperationRepository.class);
    auditService = mock(AuditService.class);
    stubRepository();
    properties = new AgentOperationProperties();
    properties.setOperationTimeout(Duration.ofSeconds(2));
    newService();
  }

  @AfterEach
  void stopExecutor() throws InterruptedException {
    executor.shutdownNow();
    executor.awaitTermination(5, TimeUnit.SECONDS);
  }

  @Test
  void executeAndAwaitReturnsResultOnSuccess() throws Exception {
    String resultJson = "{\"resourceName\":\"kg-acquire\",\"credentials\":{\"token\":\"secret\"}}";
    Future<?> completion = completeWhenSaved(OperationStatus.SUCCEEDED, resultJson);

    String result =
        service.executeAndAwait("acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null));

    assertThat(result).isEqualTo(resultJson);
    completion.get(1, TimeUnit.SECONDS);
    assertThat(operations).hasSize(1);
    OperationEntity operation = onlyOperation();
    assertThat(operation.getId()).startsWith("op-");
    assertThat(operation.getOp()).isEqualTo(OperationType.ACQUIRE);
    assertThat(operation.getAgentId()).isEqualTo(AGENT_A);
    assertThat(operation.getInstanceName()).isEqualTo(INSTANCE);
    assertThat(operation.getCreatedAt()).isNotNull();
  }

  @Test
  void executeAndAwaitThrowsOnFailure() throws Exception {
    String errorJson =
        "{\"error\":{\"httpStatus\":404,\"messageKey\":\"SLOT-1001\","
            + "\"message\":\"slot missing\"}}";
    Future<?> completion = completeWhenSaved(OperationStatus.FAILED, errorJson);

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(NotFoundException.class)
        .hasMessage("slot missing");
    completion.get(1, TimeUnit.SECONDS);
  }

  @Test
  void executeAndAwaitCancelsOnTimeout() {
    properties.setOperationTimeout(Duration.ofMillis(50));
    newService();

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .satisfies(
            exception ->
                assertThat(((ServiceUnavailableException) exception).getErrorCode())
                    .isEqualTo(AgentErrorCode.AGENT_OPERATION_TIMEOUT));

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getFinishedAt()).isNotNull();
  }

  @Test
  void executeAndAwaitThrowsCancelledWhenOperationCancelledExternally() {

    Future<?> cancelWhenSaved =
        executor.submit(
            () -> {
              long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
              while (operations.isEmpty() && System.nanoTime() < deadline) {
                Thread.yield();
              }
              OperationEntity operation = onlyOperation();
              operation.setStatus(OperationStatus.CANCELLED);
              operation.setFinishedAt(Instant.now());
              repository.save(operation);
            });

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .satisfies(
            exception ->
                assertThat(((ServiceUnavailableException) exception).getErrorCode())
                    .isEqualTo(AgentErrorCode.AGENT_OPERATION_TIMEOUT));

    assertDoesNotThrow(() -> cancelWhenSaved.get(1, TimeUnit.SECONDS));
  }

  @Test
  void executeAndAwaitInterruptedCancelsAndThrows() throws Exception {
    properties.setOperationTimeout(Duration.ofSeconds(60));

    service =
        new AgentOperationService(
            repository,
            properties,
            duration -> {
              Thread.currentThread().interrupt();
              throw new InterruptedException("injected");
            },
            JSON,
            auditService);

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasCauseInstanceOf(InterruptedException.class);

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);

    Thread.interrupted();
  }

  @Test
  void executeAndAwaitThrowsWhenOperationRowDisappears() {

    Future<?> deleteWhenSaved =
        executor.submit(
            () -> {
              long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
              while (operations.isEmpty() && System.nanoTime() < deadline) {
                Thread.yield();
              }
              operations.clear();
            });

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("disappeared");

    assertDoesNotThrow(() -> deleteWhenSaved.get(1, TimeUnit.SECONDS));
  }

  @Test
  void recordResultCompletionNotApplied_throwsInternalError() {

    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.DISPATCHED);
    when(repository.findById(operation.getId())).thenReturn(Optional.of(operation));
    when(repository.complete(
            eq(operation.getId()),
            eq(AGENT_A),
            eq(OperationStatus.SUCCEEDED),
            eq("{}"),
            any(Instant.class)))
        .thenReturn(0);

    assertThatThrownBy(() -> service.recordResult(AGENT_A, operation.getId(), "SUCCEEDED", "{}"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("completion was not applied");
  }

  @Test
  void parseRejectsNullAndUnknownOperationAndStatus() {
    assertThatThrownBy(
            () -> service.executeAndAwait(null, SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unknown agent operation: null");
    assertThatThrownBy(
            () -> service.executeAndAwait("warp", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unknown agent operation: warp");
    assertThatThrownBy(() -> service.recordResult(AGENT_A, "op-1", null, null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unknown agent result status: null");
    assertThatThrownBy(() -> service.recordResult(AGENT_A, "op-1", "WARP", null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unknown agent result status: WARP");
  }

  @Test
  void recordResultIdempotent() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISPATCHED);

    service.recordResult(AGENT_A, operation.getId(), "SUCCEEDED", "{\"done\":true}");
    Instant firstFinishedAt = operation.getFinishedAt();
    service.recordResult(AGENT_A, operation.getId(), "SUCCEEDED", "{\"done\":true}");

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(operation.getResult()).isEqualTo("{\"done\":true}");
    assertThat(operation.getFinishedAt()).isEqualTo(firstFinishedAt);
    assertThat(operations).hasSize(1);
  }

  @Test
  void recordResultCompensatesCancelledAcquire() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload("snapshot-ref"));

    service.recordResult(
        AGENT_A, operation.getId(), "SUCCEEDED", acquireResult("kg-acquire", "slot-user-1"));
    service.recordResult(
        AGENT_A, operation.getId(), "SUCCEEDED", acquireResult("kg-acquire", "slot-user-1"));

    List<OperationEntity> compensations =
        operations.values().stream()
            .filter(candidate -> candidate.getOp() == OperationType.DEPROVISION)
            .toList();
    assertThat(compensations).hasSize(1);
    OperationEntity compensation = compensations.getFirst();
    assertThat(compensation.getAgentId()).isEqualTo(AGENT_A);
    assertThat(compensation.getInstanceName()).isEqualTo(INSTANCE);
    assertThat(compensation.getSlotId()).isEqualTo(SLOT_ID);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.PENDING);
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("category").asString()).isEqualTo("postgresql");
    assertThat(payload.get("spec")).isEqualTo(JSON.readTree(operation.getPayload()).get("spec"));
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-acquire");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("slot-user-1");
    assertThat(payload.get("compensation").asBoolean()).isTrue();
    assertThat(payload.has("snapshotRef")).isFalse();
    assertThat(payload.has("credentials")).isFalse();
    assertThat(payload.get("spec").has("credentials")).isFalse();
  }

  @Test
  void recordResultCompensatesWithoutSlotUsername() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));

    service.recordResult(
        AGENT_A, operation.getId(), "SUCCEEDED", "{\"resourceName\":\"kg-nouser\"}");

    OperationEntity compensation = onlyDeprovision();
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-nouser");
    assertThat(payload.get("slotUsername").isNull()).isTrue();
    assertThat(payload.get("compensation").asBoolean()).isTrue();
  }

  @Test
  void recordResultNoCompensationForNonAcquire() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.CANCELLED);

    service.recordResult(
        AGENT_A, operation.getId(), "SUCCEEDED", acquireResult("kg-provision", "slot-user-1"));

    assertThat(operations).hasSize(1);
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
  }

  @Test
  void recordResultNoCompensationForFailedLateAcquire() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));

    service.recordResult(AGENT_A, operation.getId(), "FAILED", "{\"error\":{\"httpStatus\":500}}");

    assertThat(operations).hasSize(1);
  }

  @Test
  void recordResultSkipsCompensationWhenActiveDeprovisionExists() {
    OperationEntity cancelledAcquire =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    cancelledAcquire.setPayload(acquirePayload(null));
    saveDeprovision("kg-acquire", OperationStatus.PENDING);

    service.recordResult(
        AGENT_A, cancelledAcquire.getId(), "SUCCEEDED", acquireResult("kg-acquire", "slot-user-1"));

    assertThat(deprovisions()).hasSize(1);
  }

  @Test
  void recordResultCompensatesWhenPreviousDeprovisionCancelled() {
    OperationEntity cancelledAcquire =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    cancelledAcquire.setPayload(acquirePayload(null));
    saveDeprovision("kg-acquire", OperationStatus.CANCELLED);

    service.recordResult(
        AGENT_A, cancelledAcquire.getId(), "SUCCEEDED", acquireResult("kg-acquire", "slot-user-1"));

    List<OperationEntity> compensations = deprovisions();
    assertThat(compensations).hasSize(2);
    assertThat(compensations)
        .filteredOn(candidate -> candidate.getStatus() == OperationStatus.PENDING)
        .hasSize(1);
  }

  @Test
  void recordResultCompensatesForDifferentResourceName() {
    OperationEntity cancelledAcquire =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    cancelledAcquire.setPayload(acquirePayload(null));
    saveDeprovision("kg-other", OperationStatus.PENDING);

    service.recordResult(
        AGENT_A, cancelledAcquire.getId(), "SUCCEEDED", acquireResult("kg-acquire", "slot-user-1"));

    assertThat(
            deprovisions().stream()
                .filter(
                    candidate ->
                        "kg-acquire"
                            .equals(
                                JSON.readTree(candidate.getPayload())
                                    .path("resourceName")
                                    .asString(null)))
                .count())
        .isEqualTo(1);
  }

  @Test
  void recordResultFailsCompensationIntoAuditAndCancelled() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISPATCHED);
    compensation.setPayload(compensationPayload("kg-acquire"));

    service.recordResult(
        AGENT_A, compensation.getId(), "FAILED", "{\"error\":{\"httpStatus\":500}}");

    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(compensation.getFinishedAt()).isNotNull();
    assertThat(compensation.getResult()).isEqualTo("{\"error\":{\"httpStatus\":500}}");
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    AuditEventRecord record = captor.getValue();
    assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_COMPENSATION_FAILED);
    assertThat(record.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(record.slotId()).isEqualTo(SLOT_ID);
    assertThat(record.triggerSource()).isEqualTo(TriggerSource.API);
    JsonNode detail = JSON.readTree(record.detailJson());
    assertThat(detail.get("operationId").asString()).isEqualTo(compensation.getId());
    assertThat(detail.get("slotId").asString()).isEqualTo(SLOT_ID);
    assertThat(detail.get("agentId").asString()).isEqualTo(AGENT_A);
    assertThat(detail.get("instanceName").asString()).isEqualTo(INSTANCE);
  }

  @Test
  void recordResultKeepsPlainDeprovisionFailed() {
    OperationEntity deprovision =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISPATCHED);
    deprovision.setPayload(deprovisionPayload("kg-acquire", false));

    service.recordResult(
        AGENT_A, deprovision.getId(), "FAILED", "{\"error\":{\"httpStatus\":500}}");

    assertThat(deprovision.getStatus()).isEqualTo(OperationStatus.FAILED);

    verify(auditService, never()).record( any( AuditEventRecord.class));

  }

  @Test
  void recordResultSucceedsCompensationQuietly() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISPATCHED);
    compensation.setPayload(compensationPayload("kg-acquire"));

    service.recordResult(AGENT_A, compensation.getId(), "SUCCEEDED", "{}");

    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);

    verify(auditService, never()).record( any( AuditEventRecord.class));

  }

  @Test
  void recordResultFallsBackToCancelledPathWhenCompleteLosesRace() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISPATCHED);
    when(repository.complete(
            eq(operation.getId()),
            eq(AGENT_A),
            any(OperationStatus.class),
            any(),
            any(Instant.class)))
        .thenAnswer(
            invocation -> {
              operation.setStatus(OperationStatus.CANCELLED);
              operation.setFinishedAt(Instant.now());
              return 0;
            });

    service.recordResult(AGENT_A, operation.getId(), "SUCCEEDED", "{\"done\":true}");

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getResult()).isEqualTo("{\"done\":true}");

    verify(auditService, never()).record( any( AuditEventRecord.class));

  }

  @Test
  void pollSkipsCandidateLostRaceAndTakesNext() {
    OperationEntity stolen = saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.PENDING);
    OperationEntity next = saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.PENDING);
    when(repository.markDispatched(eq(stolen.getId()), any(Instant.class))).thenReturn(0);

    OperationEntity dispatched = service.poll(AGENT_A);

    assertThat(dispatched).isNotNull();
    assertThat(dispatched.getId()).isEqualTo(next.getId());
    assertThat(dispatched.getStatus()).isEqualTo(OperationStatus.DISPATCHED);
    assertThat(stolen.getStatus()).isEqualTo(OperationStatus.PENDING);
    assertThat(service.poll(AGENT_A)).isNull();
  }

  @Test
  void pollIsolatesByAgent() {
    OperationEntity agentAOperation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.PENDING);
    OperationEntity agentBOperation =
        saveOperation(OperationType.ACQUIRE, AGENT_B, OperationStatus.PENDING);

    OperationEntity dispatched = service.poll(AGENT_A);

    assertThat(dispatched).isNotNull();
    assertThat(dispatched.getId()).isEqualTo(agentAOperation.getId());
    assertThat(dispatched.getStatus()).isEqualTo(OperationStatus.DISPATCHED);
    assertThat(dispatched.getDispatchedAt()).isNotNull();
    assertThat(agentAOperation.getStatus()).isEqualTo(OperationStatus.DISPATCHED);
    assertThat(agentBOperation.getStatus()).isEqualTo(OperationStatus.PENDING);
    assertThat(service.poll(AGENT_A)).isNull();
  }

  @Test
  void flagStaleCompensationsCancelsTimedOutCompensation() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISPATCHED);
    compensation.setPayload(compensationPayload("kg-acquire"));
    Instant now = Instant.parse("2026-01-02T00:00:00Z");

    int flagged = service.flagStaleCompensations(now);

    assertThat(flagged).isEqualTo(1);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(compensation.getFinishedAt()).isEqualTo(now);
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    AuditEventRecord record = captor.getValue();
    assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_COMPENSATION_FAILED);
    assertThat(record.triggerSource()).isEqualTo(TriggerSource.SWEEPER);
    assertThat(record.operator()).isEqualTo("system");
    JsonNode detail = JSON.readTree(record.detailJson());
    assertThat(detail.get("operationId").asString()).isEqualTo(compensation.getId());
    assertThat(detail.get("agentId").asString()).isEqualTo(AGENT_A);
  }

  @Test
  void flagStaleCompensationsSkipsPlainDeprovision() {
    OperationEntity deprovision =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISPATCHED);
    deprovision.setPayload(deprovisionPayload("kg-acquire", false));

    int flagged = service.flagStaleCompensations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(flagged).isEqualTo(0);
    assertThat(deprovision.getStatus()).isEqualTo(OperationStatus.DISPATCHED);

    verify(auditService, never()).record( any( AuditEventRecord.class));

  }

  @Test
  void flagStaleCompensationsKeepsFreshCompensation() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISPATCHED);
    compensation.setPayload(compensationPayload("kg-acquire"));
    compensation.setDispatchedAt(Instant.parse("2026-01-01T23:59:58Z"));
    properties.setOperationTimeout(null);
    properties.getOperationTimeouts().put("deprovision", Duration.ofSeconds(10));
    newService();

    int flagged = service.flagStaleCompensations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(flagged).isEqualTo(0);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.DISPATCHED);

    verify(auditService, never()).record( any( AuditEventRecord.class));

  }

  @Test
  void flagStaleCompensationsSkipsAlreadyUpdatedRow() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISPATCHED);
    compensation.setPayload(compensationPayload("kg-acquire"));
    when(repository.updateStatus(
            eq(compensation.getId()),
            eq(List.of(OperationStatus.DISPATCHED)),
            eq(OperationStatus.CANCELLED),
            any(Instant.class)))
        .thenReturn(0);

    int flagged = service.flagStaleCompensations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(flagged).isEqualTo(0);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.DISPATCHED);

    verify(auditService, never()).record( any( AuditEventRecord.class));

  }

  private void newService() {
    service = new AgentOperationService(repository, properties, duration -> {}, JSON, auditService);
  }

  private Future<?> completeWhenSaved(OperationStatus status, String resultJson) {
    return executor.submit(
        () -> {
          long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
          while (operations.isEmpty() && System.nanoTime() < deadline) {
            Thread.yield();
          }
          if (operations.isEmpty()) {
            throw new AssertionError("operation was not inserted within 5 seconds");
          }
          OperationEntity operation = onlyOperation();
          operation.setStatus(status);
          operation.setResult(resultJson);
          operation.setFinishedAt(Instant.now());
          repository.save(operation);
        });
  }

  private OperationEntity saveOperation(OperationType op, String agentId, OperationStatus status) {
    int sequence = ids.incrementAndGet();
    OperationEntity operation = new OperationEntity();
    operation.setId("test-op-" + sequence);
    operation.setSlotId(SLOT_ID);
    operation.setOp(op);
    operation.setAgentId(agentId);
    operation.setInstanceName(INSTANCE);
    operation.setPayload(acquirePayload(null));
    operation.setStatus(status);
    operation.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(sequence));
    if (status == OperationStatus.DISPATCHED) {
      operation.setDispatchedAt(operation.getCreatedAt());
    }
    if (status == OperationStatus.CANCELLED) {
      operation.setFinishedAt(operation.getCreatedAt());
    }
    return repository.save(operation);
  }

  private OperationEntity saveDeprovision(String resourceName, OperationStatus status) {
    OperationEntity operation = saveOperation(OperationType.DEPROVISION, AGENT_A, status);
    operation.setPayload(deprovisionPayload(resourceName, false));
    return operation;
  }

  private OperationEntity onlyOperation() {
    assertThat(operations).hasSize(1);
    return operations.values().iterator().next();
  }

  private OperationEntity onlyDeprovision() {
    List<OperationEntity> candidates = deprovisions();
    assertThat(candidates).hasSize(1);
    return candidates.getFirst();
  }

  private List<OperationEntity> deprovisions() {
    return operations.values().stream()
        .filter(candidate -> candidate.getOp() == OperationType.DEPROVISION)
        .sorted(Comparator.comparing(OperationEntity::getId))
        .toList();
  }

  private static String acquirePayload(String snapshotRef) {
    return "{\"category\":\"postgresql\",\"spec\":{\"category\":\"postgresql\"}"
        + (snapshotRef == null ? "" : ",\"snapshotRef\":\"" + snapshotRef + "\"")
        + "}";
  }

  private static String acquireResult(String resourceName, String slotUsername) {
    return "{\"resourceName\":\""
        + resourceName
        + "\",\"credentials\":{\"username\":\""
        + slotUsername
        + "\",\"password\":\"secret\"}}";
  }

  private static String deprovisionPayload(String resourceName, boolean compensation) {
    return "{\"category\":\"postgresql\",\"spec\":{\"category\":\"postgresql\"}"
        + ",\"resourceName\":\""
        + resourceName
        + "\",\"slotUsername\":\"slot-user-1\""
        + (compensation ? ",\"compensation\":true" : "")
        + "}";
  }

  private static String compensationPayload(String resourceName) {
    return deprovisionPayload(resourceName, true);
  }

  private void stubRepository() {
    when(repository.save(any(OperationEntity.class)))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = invocation.getArgument(0);
              operations.put(operation.getId(), operation);
              return operation;
            });
    when(repository.findById(anyString()))
        .thenAnswer(invocation -> Optional.ofNullable(operations.get(invocation.getArgument(0))));
    when(repository.findAll()).thenAnswer(invocation -> List.copyOf(operations.values()));
    when(repository.findByAgentIdAndStatusOrderByCreatedAtAsc(anyString(), any()))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(
                        operation ->
                            operation.getAgentId().equals(invocation.getArgument(0, String.class))
                                && operation.getStatus()
                                    == invocation.getArgument(1, OperationStatus.class))
                    .sorted(Comparator.comparing(OperationEntity::getCreatedAt))
                    .toList());
    when(repository.markDispatched(anyString(), any(Instant.class)))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = operations.get(invocation.getArgument(0, String.class));
              if (operation == null || operation.getStatus() != OperationStatus.PENDING) {
                return 0;
              }
              operation.setStatus(OperationStatus.DISPATCHED);
              operation.setDispatchedAt(invocation.getArgument(1, Instant.class));
              return 1;
            });
    when(repository.updateStatus(anyString(), any(), any(), any(Instant.class)))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = operations.get(invocation.getArgument(0, String.class));
              @SuppressWarnings("unchecked")
              Iterable<OperationStatus> expected = invocation.getArgument(1, Iterable.class);
              if (operation == null || !contains(expected, operation.getStatus())) {
                return 0;
              }
              operation.setStatus(invocation.getArgument(2, OperationStatus.class));
              operation.setFinishedAt(invocation.getArgument(3, Instant.class));
              return 1;
            });
    when(repository.complete(
            anyString(), anyString(), any(OperationStatus.class), any(), any(Instant.class)))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = operations.get(invocation.getArgument(0, String.class));
              if (operation == null
                  || !operation.getAgentId().equals(invocation.getArgument(1, String.class))
                  || operation.getStatus() != OperationStatus.DISPATCHED) {
                return 0;
              }
              operation.setStatus(invocation.getArgument(2, OperationStatus.class));
              operation.setResult(invocation.getArgument(3, String.class));
              operation.setFinishedAt(invocation.getArgument(4, Instant.class));
              return 1;
            });
    when(repository.recordCancelled(anyString(), anyString(), any()))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = operations.get(invocation.getArgument(0, String.class));
              if (operation == null
                  || !operation.getAgentId().equals(invocation.getArgument(1, String.class))
                  || operation.getStatus() != OperationStatus.CANCELLED
                  || operation.getResult() != null) {
                return 0;
              }
              operation.setResult(invocation.getArgument(2, String.class));
              return 1;
            });
    when(repository.findBySlotIdAndOpAndStatusIn(anyString(), any(), any()))
        .thenAnswer(
            invocation -> {
              @SuppressWarnings("unchecked")
              List<OperationStatus> statuses = invocation.getArgument(2, List.class);
              return operations.values().stream()
                  .filter(
                      operation ->
                          operation.getSlotId().equals(invocation.getArgument(0, String.class))
                              && operation.getOp() == invocation.getArgument(1, OperationType.class)
                              && contains(statuses, operation.getStatus()))
                  .toList();
            });
    when(repository.findByOpAndStatusAndDispatchedAtBefore(any(), any(), any(Instant.class)))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(
                        operation ->
                            operation.getOp() == invocation.getArgument(0, OperationType.class)
                                && operation.getStatus()
                                    == invocation.getArgument(1, OperationStatus.class)
                                && operation.getDispatchedAt() != null
                                && operation
                                    .getDispatchedAt()
                                    .isBefore((Instant) invocation.getArgument(2)))
                    .toList());
  }

  private static boolean contains(Iterable<OperationStatus> statuses, OperationStatus actual) {
    for (OperationStatus status : statuses) {
      if (status == actual) {
        return true;
      }
    }
    return false;
  }
}
