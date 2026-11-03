/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

@ConfigurationProperties(prefix = "kailash.agent")
public class AgentOperationProperties {

  private Duration operationTimeout;

  private Map<String, Duration> operationTimeouts = new ConcurrentHashMap<>();

  private Duration pollInterval = Duration.ofMillis(200);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration heartbeatTimeout = Duration.ofSeconds(30);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration downAlertThreshold = Duration.ofMinutes(15);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration healthScanInterval = Duration.ofSeconds(10);

  private int heartbeatIntervalSeconds = 10;

  @DurationUnit(ChronoUnit.HOURS)
  private Duration operationRetention = Duration.ofHours(24);

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration operationRetentionScanInterval = Duration.ofSeconds(60);

  public Duration getOperationTimeout() {
    return operationTimeout;
  }

  public void setOperationTimeout(Duration operationTimeout) {
    this.operationTimeout = operationTimeout;
  }

  public Map<String, Duration> getOperationTimeouts() {
    return operationTimeouts;
  }

  public void setOperationTimeouts(Map<String, Duration> operationTimeouts) {
    this.operationTimeouts = new ConcurrentHashMap<>(operationTimeouts);
  }

  public Duration getPollInterval() {
    return pollInterval;
  }

  public void setPollInterval(Duration pollInterval) {
    this.pollInterval = pollInterval;
  }

  public Duration getHeartbeatTimeout() {
    return heartbeatTimeout;
  }

  public void setHeartbeatTimeout(Duration heartbeatTimeout) {
    this.heartbeatTimeout = heartbeatTimeout;
  }

  public Duration getDownAlertThreshold() {
    return downAlertThreshold;
  }

  public void setDownAlertThreshold(Duration downAlertThreshold) {
    this.downAlertThreshold = downAlertThreshold;
  }

  public int getHeartbeatIntervalSeconds() {
    return heartbeatIntervalSeconds;
  }

  public void setHeartbeatIntervalSeconds(int heartbeatIntervalSeconds) {
    this.heartbeatIntervalSeconds = heartbeatIntervalSeconds;
  }

  public Duration getHealthScanInterval() {
    return healthScanInterval;
  }

  public void setHealthScanInterval(Duration healthScanInterval) {
    this.healthScanInterval = healthScanInterval;
  }

  public Duration getOperationRetention() {
    return operationRetention;
  }

  public void setOperationRetention(Duration operationRetention) {
    this.operationRetention = operationRetention;
  }

  public Duration getOperationRetentionScanInterval() {
    return operationRetentionScanInterval;
  }

  public void setOperationRetentionScanInterval(Duration operationRetentionScanInterval) {
    this.operationRetentionScanInterval = operationRetentionScanInterval;
  }

  public Duration resolveOperationTimeout(
      OperationType operationType, boolean acquireWithSnapshot) {
    OperationType effectiveType =
        operationType == OperationType.ACQUIRE && acquireWithSnapshot
            ? OperationType.RESTORE
            : operationType;
    Duration perOperation = operationTimeouts.get(configurationKey(effectiveType));
    if (perOperation != null) {
      return perOperation;
    }
    if (operationTimeout != null) {
      return operationTimeout;
    }
    return switch (effectiveType) {
      case ACQUIRE, DEPROVISION -> Duration.ofSeconds(60);
      case PROVISION -> Duration.ofSeconds(600);
      case SNAPSHOT, RESTORE -> Duration.ofSeconds(1800);
    };
  }

  @PostConstruct
  public void validate() {
    requirePositive("kailash.agent.poll-interval", pollInterval);
    if (operationTimeout != null) {
      requirePositive("kailash.agent.operation-timeout", operationTimeout);
    }
    operationTimeouts.forEach(
        (operation, timeout) -> {

          if (operation == null) {
            throw new InternalErrorException(
                SystemErrorCode.CONFIGURATION_ERROR,
                "kailash.agent.operation-timeouts has unknown operation: null");
          }
          try {
            OperationType.valueOf(operation.toUpperCase(Locale.ROOT));
          } catch (IllegalArgumentException exception) {
            throw new InternalErrorException(
                SystemErrorCode.CONFIGURATION_ERROR,
                "kailash.agent.operation-timeouts has unknown operation: " + operation,
                exception);
          }
          if (!configurationKey(OperationType.valueOf(operation.toUpperCase(Locale.ROOT)))
              .equals(operation)) {
            throw new InternalErrorException(
                SystemErrorCode.CONFIGURATION_ERROR,
                "kailash.agent.operation-timeouts keys must be lowercase: " + operation);
          }
          requirePositive("kailash.agent.operation-timeouts." + operation, timeout);
        });
    requirePositive("kailash.agent.heartbeat-timeout", heartbeatTimeout);
    requirePositive("kailash.agent.health-scan-interval", healthScanInterval);
    if (heartbeatIntervalSeconds < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent.heartbeat-interval-seconds must be >= 1, got: "
              + heartbeatIntervalSeconds);
    }
    if (heartbeatTimeout.toSeconds() <= heartbeatIntervalSeconds) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent.heartbeat-timeout must be > kailash.agent.heartbeat-interval-seconds"
              + " (timeout must tolerate one missed beat), got: "
              + heartbeatTimeout
              + " <= "
              + heartbeatIntervalSeconds
              + "s");
    }
    requirePositive(
        "kailash.agent.operation-retention-scan-interval", operationRetentionScanInterval);
    if (downAlertThreshold.compareTo(heartbeatTimeout) <= 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.agent.down-alert-threshold must be > kailash.agent.heartbeat-timeout, got: "
              + downAlertThreshold
              + " <= "
              + heartbeatTimeout);
    }

  }

  private static String configurationKey(OperationType operationType) {
    return operationType.name().toLowerCase(Locale.ROOT);
  }

  private static void requirePositive(String key, Duration value) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR, key + " must be > 0, got: " + value);
    }
  }
}
