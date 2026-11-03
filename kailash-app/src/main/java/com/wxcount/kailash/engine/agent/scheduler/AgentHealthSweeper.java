/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AgentHealthSweeper implements SchedulingConfigurer {

  private final AgentRegistryFacade agentRegistryFacade;
  private final AgentOperationProperties properties;

  public AgentHealthSweeper(
      AgentRegistryFacade agentRegistryFacade, AgentOperationProperties properties) {
    this.agentRegistryFacade = agentRegistryFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::sweepOnce, properties.getHealthScanInterval());
  }

  void sweepOnce() {
    try {
      agentRegistryFacade.sweepAgentHealth();
    } catch (Exception e) {
      log.error("[agent-health] sweep round failed unexpectedly", e);
    }
  }
}
