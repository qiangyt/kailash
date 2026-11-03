/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateTenantRequest(
    @NotBlank @Size(max = 64) String tenantId,
    List<String> sitePriority,
    @NotNull Boolean providerFallback,
    @PositiveOrZero Integer providerSlotQuota) {}
