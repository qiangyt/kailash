/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.controller;

import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentResultRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentSnapshotsResponse;
import com.wxcount.kailash.engine.agent.facade.AgentOperationFacade;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.engine.slot.facade.SnapshotFacade;
import com.wxcount.kailash.sdk.auth.AuthContext;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/dataplane/agents")
@Hidden
public class DataplaneAgentController {

  private final AgentRegistryFacade agentRegistryFacade;
  private final AgentOperationFacade agentOperationFacade;
  private final SnapshotFacade snapshotFacade;

  public DataplaneAgentController(
      AgentRegistryFacade agentRegistryFacade,
      AgentOperationFacade agentOperationFacade,
      SnapshotFacade snapshotFacade) {
    this.agentRegistryFacade = agentRegistryFacade;
    this.agentOperationFacade = agentOperationFacade;
    this.snapshotFacade = snapshotFacade;
  }

  @PostMapping("/register")
  public AgentRegisterResponse register(@Valid @RequestBody AgentRegisterRequest request) {
    return agentRegistryFacade.register(AuthContext.get(), request);
  }

  @PostMapping("/heartbeat")
  public void heartbeat(@Valid @RequestBody AgentHeartbeatRequest request) {
    agentRegistryFacade.heartbeat(AuthContext.get(), request);
  }

  @PostMapping("/operations:poll")
  public AgentPollResponse poll(@Valid @RequestBody AgentPollRequest request) {
    return agentOperationFacade.pollAndAwait(AuthContext.get(), request.effectiveWaitSeconds());
  }

  @PostMapping("/operations/{operationId}/result")
  public void result(
      @PathVariable("operationId") String operationId,
      @Valid @RequestBody AgentResultRequest request) {
    agentOperationFacade.recordResult(
        AuthContext.get(), operationId, request.status(), request.result());
  }

  @GetMapping("/snapshots")
  public AgentSnapshotsResponse snapshots() {
    return snapshotFacade.listAgentSnapshotRefs(AuthContext.get());
  }
}
