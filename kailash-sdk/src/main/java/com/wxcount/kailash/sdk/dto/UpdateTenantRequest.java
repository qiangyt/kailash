/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

public record UpdateTenantRequest(
    List<String> sitePriority,
    @NotNull Boolean providerFallback,
    @PositiveOrZero Integer providerSlotQuota) {}
