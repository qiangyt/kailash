/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;

public interface SlotApi {

  Slot acquire(AcquireRequest request);

  void release(String slotId, boolean forceDrop);

  void provision(String slotId, ProvisionRequest body);

  Snapshot snapshot(String slotId, SnapshotCreateRequest body);
}
