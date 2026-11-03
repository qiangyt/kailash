/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import java.util.List;

public record TenantResponse(
    String tenantId,
    List<String> sitePriority,
    boolean providerFallback,
    Integer providerSlotQuota,
    Instant createdAt,
    Instant updatedAt) {}
