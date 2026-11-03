/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

public record InstanceRegistration(
    @JsonProperty("version") String version,
    @JsonProperty("endpoint") @NotBlank String endpoint,
    @JsonProperty("managementUrl") String managementUrl,
    @JsonProperty("adminCredentials") SlotCredentials adminCredentials,
    @JsonProperty("capacity") @NotNull @Min(1) Integer capacity,
    @JsonProperty("attributes") Map<String, String> attributes) {}
