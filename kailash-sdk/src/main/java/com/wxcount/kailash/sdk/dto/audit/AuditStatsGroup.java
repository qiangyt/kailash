/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuditStatsGroup(
    String key,
    long acquireCount,
    long acquireFailureCount,
    long releaseCount,
    long avgLifetimeMs,
    long maxLifetimeMs,
    long totalLifetimeMs,
    List<AuditStatsBucket> buckets) {}
