/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentOperationPropertiesTest {

  @Test
  void resolveUsesBuiltInDefaultsPerOperation() {
    AgentOperationProperties properties = new AgentOperationProperties();

    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, false))
        .isEqualTo(Duration.ofSeconds(60));
    assertThat(properties.resolveOperationTimeout(OperationType.DEPROVISION, false))
        .isEqualTo(Duration.ofSeconds(60));
    assertThat(properties.resolveOperationTimeout(OperationType.PROVISION, false))
        .isEqualTo(Duration.ofSeconds(600));
    assertThat(properties.resolveOperationTimeout(OperationType.SNAPSHOT, false))
        .isEqualTo(Duration.ofSeconds(1800));
    assertThat(properties.resolveOperationTimeout(OperationType.RESTORE, false))
        .isEqualTo(Duration.ofSeconds(1800));
  }

  @Test
  void resolvePrefersPerOperationOverGlobal() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setOperationTimeout(Duration.ofSeconds(90));
    properties.getOperationTimeouts().put("provision", Duration.ofSeconds(120));

    assertThat(properties.resolveOperationTimeout(OperationType.PROVISION, false))
        .isEqualTo(Duration.ofSeconds(120));
    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, false))
        .isEqualTo(Duration.ofSeconds(90));
    assertThat(properties.resolveOperationTimeout(OperationType.SNAPSHOT, false))
        .isEqualTo(Duration.ofSeconds(90));
  }

  @Test
  void resolveFallsBackToGlobalWhenNoPerOperationValue() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setOperationTimeout(Duration.ofSeconds(45));

    for (OperationType operationType : OperationType.values()) {
      assertThat(properties.resolveOperationTimeout(operationType, false))
          .isEqualTo(Duration.ofSeconds(45));
    }
  }

  @Test
  void resolveAcquireWithSnapshotRefUsesRestoreTier() {
    AgentOperationProperties properties = new AgentOperationProperties();

    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, true))
        .isEqualTo(Duration.ofSeconds(1800));

    properties.getOperationTimeouts().put("restore", Duration.ofSeconds(30));
    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, true))
        .isEqualTo(Duration.ofSeconds(30));
    assertThat(properties.resolveOperationTimeout(OperationType.ACQUIRE, false))
        .isEqualTo(Duration.ofSeconds(60));
  }

  @Test
  void pollIntervalDefaultsTo200Millis() {
    assertThat(new AgentOperationProperties().getPollInterval()).isEqualTo(Duration.ofMillis(200));
  }
}
