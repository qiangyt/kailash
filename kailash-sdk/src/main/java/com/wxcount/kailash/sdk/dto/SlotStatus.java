/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

public enum SlotStatus {

  ALLOCATING,

  ALLOCATED,

  PROVISIONING,

  PROVISIONED,

  FAILED,

  RELEASING,

  SNAPSHOTTING,

  RESTORING;

  public boolean isTransitional() {
    return switch (this) {
      case ALLOCATING, PROVISIONING, RELEASING, SNAPSHOTTING, RESTORING -> true;
      case ALLOCATED, PROVISIONED, FAILED -> false;
    };
  }
}
