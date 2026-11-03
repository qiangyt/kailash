/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record AgentPollRequest(@Min(0) @Max(30) Integer waitSeconds) {

  public static final int DEFAULT_WAIT_SECONDS = 30;

  public int effectiveWaitSeconds() {
    return waitSeconds == null ? DEFAULT_WAIT_SECONDS : waitSeconds;
  }
}
