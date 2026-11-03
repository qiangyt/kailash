/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record InstanceDescriptor(
    @JsonProperty("name") String name,
    @JsonProperty("category") String category,
    @JsonProperty("version") String version,
    @JsonProperty("endpoint") String endpoint,
    @JsonProperty("managementUrl") String managementUrl,
    @JsonProperty("healthy") boolean healthy,
    @JsonProperty("activeSlots") long activeSlots,
    @JsonProperty("capacity") int capacity,
    @JsonProperty("origin") String origin,
    @JsonProperty("agentId") String agentId,
    @JsonProperty("tenantId") String tenantId,
    @JsonProperty("site") String site) {

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public InstanceDescriptor(
      String name,
      String category,
      String version,
      String endpoint,
      String managementUrl,
      boolean healthy,
      long activeSlots,
      int capacity,
      String origin,
      String agentId) {
    this(
        name,
        category,
        version,
        endpoint,
        managementUrl,
        healthy,
        activeSlots,
        capacity,
        origin,
        agentId,
        null,
        null);
  }
}
