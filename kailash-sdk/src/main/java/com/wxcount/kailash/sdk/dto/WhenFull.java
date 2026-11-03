/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public enum WhenFull {
  @JsonProperty("FAIL_FAST")
  FAIL_FAST,

  @JsonProperty("WAIT")
  WAIT
}
