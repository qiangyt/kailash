/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

public record SlotView(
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
    String ownerUsername,
    String ownerNickName,
    String callerApp,
    String callerRun,
    Instant createdAt) {

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SlotView(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      String channelPrefix,
      Instant expiresAt,
      String ownerUsername,
      String ownerNickName,
      String callerApp,
      String callerRun,
      Instant createdAt) {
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
        ownerUsername,
        ownerNickName,
        callerApp,
        callerRun,
        createdAt);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SlotView(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      Instant expiresAt,
      String ownerUsername,
      String ownerNickName,
      String callerApp,
      String callerRun,
      Instant createdAt) {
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
        ownerUsername,
        ownerNickName,
        callerApp,
        callerRun,
        createdAt);
  }
}
