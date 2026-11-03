/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import java.time.Instant;

public record AuditStatsBucket(
    Instant bucketStart,
    long acquireCount,
    long acquireFailureCount,
    long releaseCount,
    long avgLifetimeMs,
    long maxLifetimeMs,
    long totalLifetimeMs) {}
