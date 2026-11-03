/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record CategoryInfo(
    @JsonProperty("category") String category,
    @JsonProperty("specType") String specType,
    @JsonProperty("supportedVersions") List<String> supportedVersions,
    @JsonProperty("sdkVersion") String sdkVersion,
    @JsonProperty("enabled") boolean enabled,
    @JsonProperty("instanceCount") int instanceCount,
    @JsonProperty("healthyCount") int healthyCount,
    @JsonProperty("totalCapacity") int totalCapacity,
    @JsonProperty("totalUsed") long totalUsed) {}
