/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InstancePoolPropertiesTest {

  @Test
  void defaults_passValidation() {
    InstancePoolProperties props = new InstancePoolProperties();

    assertThat(props.getProbeInterval()).isEqualTo(Duration.ofSeconds(10));
    assertThat(props.getProbeFailureThreshold()).isEqualTo(3);
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void probeFailureThresholdZero_rejected() {
    InstancePoolProperties props = new InstancePoolProperties();
    props.setProbeFailureThreshold(0);
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("probe-failure-threshold");
  }

  @Test
  void probeFailureThresholdNegative_rejected() {
    InstancePoolProperties props = new InstancePoolProperties();
    props.setProbeFailureThreshold(-2);
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("probe-failure-threshold");
  }

  @Test
  void probeFailureThresholdOne_allowed() {

    InstancePoolProperties props = new InstancePoolProperties();
    props.setProbeFailureThreshold(1);
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void probeIntervalBelowOneSecond_rejected() {
    InstancePoolProperties props = new InstancePoolProperties();
    props.setProbeInterval(Duration.ofMillis(500));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("probe-interval");
  }

  @Test
  void probeIntervalNull_rejected() {
    InstancePoolProperties props = new InstancePoolProperties();
    props.setProbeInterval(null);
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("probe-interval");
  }
}
