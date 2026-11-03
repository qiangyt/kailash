/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

public record Slot(
    String slotId,
    String category,
    String resourceName,
    String endpoint,
    SlotCredentials credentials,
    SlotStatus status,
    String managementUrl,
    String channelPrefix,
    Instant expiresAt,
    String tenantId,
    String site,
    Boolean provider,
    InstanceDescriptor instance) {

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public Slot(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      String channelPrefix,
      Instant expiresAt,
      InstanceDescriptor instance) {
    this(
        slotId,
        category,
        resourceName,
        endpoint,
        credentials,
        status,
        managementUrl,
        channelPrefix,
        expiresAt,
        null,
        null,
        false,
        instance);
  }

  public Slot(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      Instant expiresAt,
      InstanceDescriptor instance) {
    this(
        slotId,
        category,
        resourceName,
        endpoint,
        credentials,
        status,
        managementUrl,
        null,
        expiresAt,
        instance);
  }
}
