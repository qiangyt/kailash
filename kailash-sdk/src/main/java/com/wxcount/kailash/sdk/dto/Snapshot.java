/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

/**
 * slot snapshot (used to skip provision during restore).
 *
 * <p>snapshotId is globally unique; restore rebuilds the slot's provisioned state by snapshotId,
 * sparing the re-load of seed data.
 *
 * @param snapshotId snapshot unique identifier
 * @param slotId the associated slot
 * @param createdAt snapshot creation time (UTC)
 * @param autoDeleteOnRelease whether to cascade-delete this snapshot on release (2026-10-20 design
 *     D1': true = the baseline dies with the slot (default); false = the template-snapshot D1
 *     opt-in — kept on release, reclaimed by an explicit DELETE)
 * @author kailash-sdk
 * @since 1.0
 */
public record Snapshot(
    String snapshotId, String slotId, Instant createdAt, boolean autoDeleteOnRelease) {}
