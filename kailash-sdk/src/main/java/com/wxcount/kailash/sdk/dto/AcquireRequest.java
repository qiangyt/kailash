/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AcquireRequest(
    @NotNull @Valid SlotSpec spec,
    @JsonProperty("snapshotId") String snapshotId,
    @JsonProperty("whenFull") WhenFull whenFull,
    @JsonProperty("clientId")
        @Size(max = 128)
        @Pattern(regexp = "\\P{C}*", message = "must contain only printable characters")
        String clientId) {

  public AcquireRequest(SlotSpec spec) {
    this(spec, null, WhenFull.FAIL_FAST, null);
  }

  public AcquireRequest(SlotSpec spec, WhenFull whenFull) {
    this(spec, null, whenFull, null);
  }

  public AcquireRequest(SlotSpec spec, String snapshotId, WhenFull whenFull) {
    this(spec, snapshotId, whenFull, null);
  }
}
