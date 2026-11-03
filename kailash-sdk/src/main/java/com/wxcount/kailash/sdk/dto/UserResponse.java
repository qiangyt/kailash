/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

public record UserResponse(
    @JsonProperty("id") String id,
    @JsonProperty("username") String username,
    @JsonProperty("nickName") String nickName,
    @JsonProperty("role") String role,
    @JsonProperty("tenantId") String tenantId,
    @JsonProperty("agentPool") String agentPool,
    @JsonProperty("createdAt") Instant createdAt) {}
