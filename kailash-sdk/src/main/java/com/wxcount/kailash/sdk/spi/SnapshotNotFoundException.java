/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

public class SnapshotNotFoundException extends SnapshotStoreException {

  public SnapshotNotFoundException(String snapshotRef) {
    super("snapshot payload not found, ref=" + snapshotRef);
  }
}
