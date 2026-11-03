/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

public record Snapshot(
    String snapshotId, String slotId, Instant createdAt, boolean autoDeleteOnRelease) {}
