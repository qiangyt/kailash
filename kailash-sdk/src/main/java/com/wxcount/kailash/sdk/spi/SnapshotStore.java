/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

public interface SnapshotStore {

  void save(String snapshotRef, byte[] payload);

  byte[] load(String snapshotRef);

  void delete(String snapshotRef);

  long size(String snapshotRef);
}
