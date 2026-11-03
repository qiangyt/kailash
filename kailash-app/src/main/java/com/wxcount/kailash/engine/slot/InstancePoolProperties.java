/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

@ConfigurationProperties(prefix = "kailash.pool")
public class InstancePoolProperties {

  @DurationUnit(ChronoUnit.SECONDS)
  private Duration probeInterval = Duration.ofSeconds(10);

  private int probeFailureThreshold = 3;

  public Duration getProbeInterval() {
    return probeInterval;
  }

  public void setProbeInterval(Duration probeInterval) {
    this.probeInterval = probeInterval;
  }

  public int getProbeFailureThreshold() {
    return probeFailureThreshold;
  }

  public void setProbeFailureThreshold(int probeFailureThreshold) {
    this.probeFailureThreshold = probeFailureThreshold;
  }

  @PostConstruct
  public void validate() {
    if (probeInterval == null || probeInterval.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.pool.probe-interval must be >= 1s, got: " + probeInterval);
    }
    if (probeFailureThreshold < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.pool.probe-failure-threshold must be >= 1, got: " + probeFailureThreshold);
    }
  }
}
