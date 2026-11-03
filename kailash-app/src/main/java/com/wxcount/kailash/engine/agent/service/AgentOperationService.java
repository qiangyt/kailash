/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.misc.NanoIdGenerator;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
@Slf4j
public class AgentOperationService {

  private static final List<OperationStatus> AWAITING_STATES =
      List.of(OperationStatus.PENDING, OperationStatus.DISPATCHED);
  private static final List<OperationStatus> ACTIVE_STATES =
      List.of(OperationStatus.PENDING, OperationStatus.DISPATCHED);
  private static final String RESULT_FAILED_REASON = "AGENT_RESULT_FAILED";
  private static final String DISPATCHED_TIMEOUT_REASON = "DISPATCHED_TIMEOUT";

  @FunctionalInterface
  public interface Sleeper {
    void sleep(Duration duration) throws InterruptedException;
  }

  private final OperationRepository repository;
  private final AgentOperationProperties properties;
  private final Sleeper sleeper;
  private final ObjectMapper objectMapper;
  private final AuditService auditService;

  public AgentOperationService(
      OperationRepository repository,
      AgentOperationProperties properties,
      Sleeper sleeper,
      ObjectMapper objectMapper,
      AuditService auditService) {
    this.repository = repository;
    this.properties = properties;
    this.sleeper = sleeper;
    this.objectMapper = objectMapper;
    this.auditService = auditService;
  }

  public String executeAndAwait(
      String op, String slotId, String agentId, String instanceName, String payloadJson) {
    OperationType operationType = parseOperationType(op);
    Duration timeout =
        properties.resolveOperationTimeout(
            operationType, operationType == OperationType.ACQUIRE && hasSnapshotRef(payloadJson));
    OperationEntity pending =
        newOperation(operationType, slotId, agentId, instanceName, payloadJson);
    repository.save(pending);
    String operationId = pending.getId();
    log.info(
        "[agent-operation] created, operationId={}, op={}, slotId={}, agentId={}, instanceName={}",
        operationId,
        operationType,
        slotId,
        agentId,
        instanceName);

    long deadline = System.nanoTime() + timeout.toNanos();
    while (true) {
      OperationEntity current = requireOperation(operationId);
      if (current.getStatus() == OperationStatus.SUCCEEDED) {
        return current.getResult();
      }
      if (current.getStatus() == OperationStatus.FAILED) {
        throw failureFrom(current.getResult());
      }
      if (current.getStatus() == OperationStatus.CANCELLED) {
        throw timeoutException(operationId, operationType, timeout, null);
      }
      if (System.nanoTime() >= deadline) {
        int cancelled =
            repository.updateStatus(
                operationId, AWAITING_STATES, OperationStatus.CANCELLED, Instant.now());
        if (cancelled == 1) {
          log.warn(
              "[agent-operation] wait timed out, operationId={}, op={}, timeout={}",
              operationId,
              operationType,
              timeout);
          throw timeoutException(operationId, operationType, timeout, null);
        }

        continue;
      }
      try {
        sleeper.sleep(properties.getPollInterval());
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        int cancelled =
            repository.updateStatus(
                operationId, AWAITING_STATES, OperationStatus.CANCELLED, Instant.now());
        if (cancelled == 1) {
          log.warn(
              "[agent-operation] wait interrupted; operation cancelled, operationId={}, op={}",
              operationId,
              operationType,
              exception);
          throw timeoutException(operationId, operationType, timeout, exception);
        }

      }
    }
  }

  public OperationEntity poll(String agentId) {
    List<OperationEntity> candidates =
        repository.findByAgentIdAndStatusOrderByCreatedAtAsc(agentId, OperationStatus.PENDING);
    for (OperationEntity candidate : candidates) {
      Instant dispatchedAt = Instant.now();
      if (repository.markDispatched(candidate.getId(), dispatchedAt) == 1) {
        candidate.setStatus(OperationStatus.DISPATCHED);
        candidate.setDispatchedAt(dispatchedAt);
        log.info(
            "[agent-operation] dispatched, operationId={}, op={}, agentId={}",
            candidate.getId(),
            candidate.getOp(),
            agentId);
        return candidate;
      }
    }
    return null;
  }

  public int flagStaleCompensations(Instant now) {
    Instant cutoff =
        now.minus(properties.resolveOperationTimeout(OperationType.DEPROVISION, false));
    List<OperationEntity> candidates =
        repository.findByOpAndStatusAndDispatchedAtBefore(
            OperationType.DEPROVISION, OperationStatus.DISPATCHED, cutoff);
    int flagged = 0;
    for (OperationEntity candidate : candidates) {
      if (!isCompensation(candidate)) {
        continue;
      }
      int cancelled =
          repository.updateStatus(
              candidate.getId(),
              List.of(OperationStatus.DISPATCHED),
              OperationStatus.CANCELLED,
              now);
      if (cancelled == 1) {
        auditCompensationFailure(candidate, DISPATCHED_TIMEOUT_REASON, TriggerSource.SWEEPER);
        flagged++;
        log.warn(
            "[agent-operation] stale compensation cancelled, operationId={}, slotId={}, agentId={},"
                + " instanceName={}, dispatchedAt={}, cutoff={}",
            candidate.getId(),
            candidate.getSlotId(),
            candidate.getAgentId(),
            candidate.getInstanceName(),
            candidate.getDispatchedAt(),
            cutoff);
      }
    }
    return flagged;
  }

  public void recordResult(String agentId, String operationId, String status, String resultJson) {
    OperationStatus reportedStatus = parseReportedStatus(status);
    OperationEntity operation = requireOwnedOperation(agentId, operationId);
    if (operation.getStatus() == OperationStatus.SUCCEEDED
        || operation.getStatus() == OperationStatus.FAILED) {
      return;
    }
    if (operation.getStatus() == OperationStatus.PENDING) {
      throw resultConflict(operationId, OperationStatus.PENDING);
    }
    if (operation.getStatus() == OperationStatus.CANCELLED) {
      recordCancelledResult(operation, reportedStatus, resultJson);
      return;
    }

    boolean failedCompensation =
        reportedStatus == OperationStatus.FAILED && isCompensation(operation);
    OperationStatus recordedStatus =
        failedCompensation ? OperationStatus.CANCELLED : reportedStatus;
    int completed =
        repository.complete(operationId, agentId, recordedStatus, resultJson, Instant.now());
    if (completed == 1) {
      if (failedCompensation) {
        auditCompensationFailure(operation, RESULT_FAILED_REASON, TriggerSource.API);
        log.warn(
            "[agent-operation] compensation failed and was cancelled, operationId={}, slotId={},"
                + " agentId={}, instanceName={}",
            operationId,
            operation.getSlotId(),
            agentId,
            operation.getInstanceName());
      } else {
        log.info(
            "[agent-operation] result recorded, operationId={}, status={}, agentId={}",
            operationId,
            reportedStatus,
            agentId);
      }
      return;
    }

    OperationEntity current = requireOwnedOperation(agentId, operationId);
    if (current.getStatus() == OperationStatus.CANCELLED) {
      recordCancelledResult(current, reportedStatus, resultJson);
    } else if (current.getStatus() != OperationStatus.SUCCEEDED
        && current.getStatus() != OperationStatus.FAILED) {
      throw new InternalErrorException(
          KailashErrorCode.INTERNAL_ERROR,
          "agent operation completion was not applied, operationId=" + operationId);
    }
  }

  public List<OperationEntity> findExpiredTerminalBatch(
      List<OperationStatus> statuses, Instant cutoff, int limit) {
    return repository.findByStatusInAndFinishedAtBefore(statuses, cutoff, Limit.of(limit));
  }

  public int deleteExpiredTerminalRows(Collection<String> ids) {
    if (ids.isEmpty()) {
      return 0;
    }
    return repository.deleteByIdIn(ids);
  }

  private OperationEntity newOperation(
      OperationType op, String slotId, String agentId, String instanceName, String payloadJson) {
    OperationEntity operation = new OperationEntity();
    operation.setId(NanoIdGenerator.next("op-"));
    operation.setSlotId(slotId);
    operation.setOp(op);
    operation.setAgentId(agentId);
    operation.setInstanceName(instanceName);
    operation.setPayload(payloadJson);
    operation.setStatus(OperationStatus.PENDING);
    operation.setCreatedAt(Instant.now());
    return operation;
  }

  private OperationEntity requireOperation(String operationId) {
    return repository
        .findById(operationId)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    KailashErrorCode.INTERNAL_ERROR,
                    "agent operation disappeared while waiting, operationId=" + operationId));
  }

  private OperationEntity requireOwnedOperation(String agentId, String operationId) {
    return repository
        .findById(operationId)
        .filter(operation -> operation.getAgentId().equals(agentId))
        .orElseThrow(
            () ->
                new NotFoundException(
                    SlotErrorCode.SLOT_NOT_FOUND,
                    "agent operation not found, operationId=" + operationId));
  }

  private BaseException failureFrom(String resultJson) {
    JsonNode result = objectMapper.readTree(resultJson);
    JsonNode error = requiredField(result, "error", "FAILED result");
    JsonNode httpStatus = requiredField(error, "httpStatus", "FAILED error");
    if (!httpStatus.isNumber()) {
      throw malformedResult("FAILED error.httpStatus must be a number");
    }
    JsonNode messageKey = requiredField(error, "messageKey", "FAILED error");
    JsonNode message = error.get("message");
    return RemoteErrors.toException(
        httpStatus.asInt(),
        messageKey.asString(null),
        message == null || message.isNull() ? null : message.asString(null));
  }

  private void recordCancelledResult(
      OperationEntity operation, OperationStatus reportedStatus, String resultJson) {
    int firstLateResult =
        repository.recordCancelled(operation.getId(), operation.getAgentId(), resultJson);
    if (firstLateResult == 1) {
      compensateCancelledAcquire(operation, reportedStatus, resultJson);
    }
  }

  private void compensateCancelledAcquire(
      OperationEntity operation, OperationStatus reportedStatus, String resultJson) {
    if (operation.getOp() != OperationType.ACQUIRE
        || reportedStatus != OperationStatus.SUCCEEDED
        || resultJson == null) {
      return;
    }
    JsonNode result = objectMapper.readTree(resultJson);
    JsonNode resourceNameNode = result.get("resourceName");
    if (resourceNameNode == null || !resourceNameNode.isString()) {
      log.warn(
          "[agent-operation] cancelled ACQUIRE reported success without resourceName; no"
              + " compensation possible, cancelledOperationId={}, agentId={}, instanceName={}",
          operation.getId(),
          operation.getAgentId(),
          operation.getInstanceName());
      return;
    }
    String resourceName = resourceNameNode.asString();
    if (resourceName.isBlank() || hasActiveDeprovision(operation, resourceName)) {
      return;
    }

    JsonNode acquirePayload = objectMapper.readTree(operation.getPayload());
    ObjectNode compensationPayload = objectMapper.createObjectNode();
    compensationPayload.set(
        "category", requiredField(acquirePayload, "category", "ACQUIRE payload"));
    compensationPayload.set("spec", requiredField(acquirePayload, "spec", "ACQUIRE payload"));
    compensationPayload.put("resourceName", resourceName);
    String slotUsername = slotUsernameOf(result);
    if (slotUsername == null) {
      compensationPayload.putNull("slotUsername");
      log.warn(
          "[agent-operation] compensation created without slotUsername; driver may reject cleanup,"
              + " cancelledOperationId={}, agentId={}, instanceName={}, resourceName={},"
              + " reason=late ACQUIRE result has no non-blank credentials.username",
          operation.getId(),
          operation.getAgentId(),
          operation.getInstanceName(),
          resourceName);
    } else {
      compensationPayload.put("slotUsername", slotUsername);
    }
    compensationPayload.put("compensation", true);
    OperationEntity compensation =
        newOperation(
            OperationType.DEPROVISION,
            operation.getSlotId(),
            operation.getAgentId(),
            operation.getInstanceName(),
            objectMapper.writeValueAsString(compensationPayload));
    repository.save(compensation);
    log.info(
        "[agent-operation] compensation created, cancelledOperationId={}, compensationOperationId={},"
            + " agentId={}, instanceName={}",
        operation.getId(),
        compensation.getId(),
        operation.getAgentId(),
        operation.getInstanceName());
  }

  private boolean hasActiveDeprovision(OperationEntity operation, String resourceName) {
    List<OperationEntity> active =
        repository.findBySlotIdAndOpAndStatusIn(
            operation.getSlotId(), OperationType.DEPROVISION, ACTIVE_STATES);
    for (OperationEntity candidate : active) {
      JsonNode candidateResource =
          objectMapper.readTree(candidate.getPayload()).get("resourceName");
      if (candidateResource != null
          && candidateResource.isString()
          && resourceName.equals(candidateResource.asString())) {
        return true;
      }
    }
    return false;
  }

  private boolean isCompensation(OperationEntity operation) {
    if (operation.getOp() != OperationType.DEPROVISION) {
      return false;
    }
    JsonNode marker = objectMapper.readTree(operation.getPayload()).get("compensation");
    return marker != null && marker.isBoolean() && marker.asBoolean();
  }

  private static String slotUsernameOf(JsonNode result) {
    JsonNode credentials = result.get("credentials");
    JsonNode username = credentials == null ? null : credentials.get("username");
    if (username == null || !username.isString() || username.asString().isBlank()) {
      return null;
    }
    return username.asString();
  }

  private void auditCompensationFailure(
      OperationEntity operation, String reason, TriggerSource triggerSource) {
    JsonNode payload = objectMapper.readTree(operation.getPayload());
    ObjectNode detail = objectMapper.createObjectNode();
    detail.put("reason", reason);
    detail.put("operationId", operation.getId());
    detail.put("slotId", operation.getSlotId());
    detail.put("agentId", operation.getAgentId());
    detail.put("instanceName", operation.getInstanceName());
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_COMPENSATION_FAILED)
            .outcome(AuditEventRecord.OUTCOME_FAILURE)
            .slotId(operation.getSlotId())
            .category(payload.path("category").asString(null))
            .operator(triggerSource == TriggerSource.SWEEPER ? "system" : operation.getAgentId())
            .triggerSource(triggerSource)
            .failureReason(reason)
            .resourceName(payload.path("resourceName").asString(null))
            .detailJson(objectMapper.writeValueAsString(detail))
            .build());
  }

  private boolean hasSnapshotRef(String payloadJson) {
    JsonNode snapshotRef = objectMapper.readTree(payloadJson).get("snapshotRef");
    return snapshotRef != null && !snapshotRef.isNull();
  }

  private JsonNode requiredField(JsonNode parent, String field, String context) {
    JsonNode value = parent == null ? null : parent.get(field);
    if (value == null || value.isNull()) {
      throw malformedResult(context + " missing " + field);
    }
    return value;
  }

  private InternalErrorException malformedResult(String detail) {
    return new InternalErrorException(KailashErrorCode.INTERNAL_ERROR, detail);
  }

  private static OperationType parseOperationType(String op) {

    if (op == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "unknown agent operation: null");
    }
    try {
      return OperationType.valueOf(op.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException exception) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "unknown agent operation: " + op, exception);
    }
  }

  private static OperationStatus parseReportedStatus(String status) {

    if (status == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "unknown agent result status: null");
    }
    try {
      OperationStatus reported = OperationStatus.valueOf(status.toUpperCase(Locale.ROOT));
      if (reported != OperationStatus.SUCCEEDED && reported != OperationStatus.FAILED) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "agent result status must be SUCCEEDED or FAILED, got: " + status);
      }
      return reported;
    } catch (IllegalArgumentException exception) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "unknown agent result status: " + status, exception);
    }
  }

  private static ConflictException resultConflict(String operationId, OperationStatus status) {
    return new ConflictException(
        AgentErrorCode.AGENT_OPERATION_CONFLICT,
        "agent operation cannot accept result while " + status + ", operationId=" + operationId);
  }

  private static ServiceUnavailableException timeoutException(
      String operationId, OperationType op, Duration timeout, Throwable cause) {
    String message =
        "agent operation did not finish before timeout, operationId="
            + operationId
            + ", op="
            + op
            + ", timeout="
            + timeout;
    return cause == null
        ? new ServiceUnavailableException(AgentErrorCode.AGENT_OPERATION_TIMEOUT, message)
        : new ServiceUnavailableException(AgentErrorCode.AGENT_OPERATION_TIMEOUT, message, cause);
  }
}
