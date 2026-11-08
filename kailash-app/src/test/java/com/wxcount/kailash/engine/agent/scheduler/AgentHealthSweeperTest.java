/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class AgentHealthSweeperTest {

  @Test
  @DisplayName(
      "systematic failure of one facade round: the whole round catches the error, logs it, and"
          + " does not propagate to the scheduler (sweeper-pattern discipline)")
  void sweepOnceSwallowsFacadeFailure() {
    AgentRegistryFacade failingFacade = mock(AgentRegistryFacade.class);
    doThrow(new IllegalStateException("meta db unreachable"))
        .when(failingFacade)
        .sweepAgentHealth();
    AgentHealthSweeper isolated =
        new AgentHealthSweeper(failingFacade, new AgentOperationProperties());

    assertThatNoException()
        .as("the exception is contained by sweepOnce and does not escape to the Spring scheduler")
        .isThrownBy(isolated::sweepOnce);
  }

  @Test
  @DisplayName(
      "configureTasks: registers a fixed-delay task per kailash.agent.health-scan-interval")
  void configureTasksRegistersFixedDelayTask() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHealthScanInterval(Duration.ofSeconds(30));
    AgentHealthSweeper isolated =
        new AgentHealthSweeper(mock(AgentRegistryFacade.class), properties);

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
    isolated.configureTasks(registrar);

    assertThat(registrar.hasTasks()).as("the scheduled task should have been registered").isTrue();
  }
}
