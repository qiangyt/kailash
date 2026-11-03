/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.kailash.cdprelay.remote.dto.AgentOperationView;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollResponse;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.sdk.auth.AuthContext;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j
public class AgentOperationFacade {

  private static final Duration POLL_INTERVAL = Duration.ofSeconds(2);

  public static final int RETENTION_BATCH_LIMIT = 1000;

  private static final List<OperationEntity.OperationStatus> TERMINAL_STATUSES =
      List.of(
          OperationEntity.OperationStatus.SUCCEEDED,
          OperationEntity.OperationStatus.FAILED,
          OperationEntity.OperationStatus.CANCELLED);

  private final AgentOperationService agentOperationService;
  private final AgentOperationProperties properties;
  private final AgentOperationService.Sleeper sleeper;
  private final ObjectFactory<AgentOperationFacade> self;

  public AgentOperationFacade(
      AgentOperationService agentOperationService,
      AgentOperationProperties properties,
      AgentOperationService.Sleeper sleeper,
      ObjectFactory<AgentOperationFacade> self) {
    this.agentOperationService = agentOperationService;
    this.properties = properties;
    this.sleeper = sleeper;
    this.self = self;
  }

  public AgentPollResponse pollAndAwait(AuthContext.CurrentUser principal, int waitSeconds) {
    Authz.requireAgentOrRoot(principal, "agent operations poll");
    String agentId = principal.username();
    Instant deadline = Instant.now().plusSeconds(waitSeconds);
    while (true) {
      AgentOperationView operation = self.getObject().tryDispatch(agentId);
      if (operation != null) {
        return new AgentPollResponse(operation);
      }
      if (!Instant.now().isBefore(deadline)) {
        return new AgentPollResponse(null);
      }
      log.debug("[agent-facade] poll empty, waiting for next dispatch, agentId={}", agentId);
      try {
        sleeper.sleep(POLL_INTERVAL);
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        log.warn(
            "[agent-facade] poll interrupted, returning empty, agentId={}", agentId, exception);
        return new AgentPollResponse(null);
      }
    }
  }

  @Transactional
  public AgentOperationView tryDispatch(String agentId) {
    OperationEntity dispatched = agentOperationService.poll(agentId);
    return dispatched == null ? null : toView(dispatched);
  }

  @Transactional
  public void recordResult(
      AuthContext.CurrentUser principal, String operationId, String status, String result) {
    Authz.requireAgentOrRoot(principal, "agent operation result");
    agentOperationService.recordResult(principal.username(), operationId, status, result);
  }

  @Transactional
  public int sweepRetention(Instant now) {
    agentOperationService.flagStaleCompensations(now);
    Instant cutoff = now.minus(properties.getOperationRetention());
    List<OperationEntity> batch =
        agentOperationService.findExpiredTerminalBatch(
            TERMINAL_STATUSES, cutoff, RETENTION_BATCH_LIMIT);
    return agentOperationService.deleteExpiredTerminalRows(
        batch.stream().map(OperationEntity::getId).toList());
  }

  private static AgentOperationView toView(OperationEntity operation) {
    return new AgentOperationView(
        operation.getId(),
        operation.getSlotId(),
        operation.getOp().name(),
        operation.getInstanceName(),
        operation.getPayload());
  }
}
