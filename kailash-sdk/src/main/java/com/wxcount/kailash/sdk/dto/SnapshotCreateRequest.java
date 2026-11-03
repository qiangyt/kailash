/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

public record SnapshotCreateRequest(Boolean autoDeleteOnRelease) {

  public static final SnapshotCreateRequest DEFAULT = new SnapshotCreateRequest(null);

  public boolean effectiveAutoDeleteOnRelease() {
    return autoDeleteOnRelease == null || autoDeleteOnRelease;
  }
}
