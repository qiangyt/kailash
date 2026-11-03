/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;

public record InstanceHandle(
    String name,
    String category,
    String version,
    String endpoint,
    String managementUrl,
    SlotCredentials adminCredentials,
    Map<String, String> attributes) {

  public static final String PUBLIC_BASE_URL_ATTRIBUTE = "public_base_url";

  public InstanceHandle {
    attributes = attributes == null ? Map.of() : attributes;
  }

  public InstanceDescriptor toDescriptor(boolean healthy, long activeSlots, int capacity) {
    return new InstanceDescriptor(
        name,
        category,
        version,
        endpoint,
        managementUrl,
        healthy,
        activeSlots,
        capacity,
        null,
        null);
  }
}
