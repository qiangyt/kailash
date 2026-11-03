/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;

public final class SlotDrivers {

  private SlotDrivers() {}

  public static AcquireResult acquireWithSnapshotComposition(
      SlotDriver driver, ShellRequest req, SeedPayload payload, String snapshotRef) {
    AcquireResult out = driver.acquire(req);

    ShellRequest materialized =
        new ShellRequest(
            req.slotId(),
            out.resourceName(),
            out.credentials() == null ? null : out.credentials().username(),
            req.spec(),
            req.instance());
    SeedRequest seedReq = seedRequestOf(req, out);
    try {
      driver.restoreCrossNamespace(materialized, snapshotRef);
      driver.restoreCrossNamespace(seedReq, snapshotRef);
      if (payload != null) {
        driver.provision(seedReq, payload);
      }
    } catch (RuntimeException e) {
      driver.deprovision(materialized);
      throw e;
    }
    return out;
  }

  private static SeedRequest seedRequestOf(ShellRequest req, AcquireResult out) {
    return new SeedRequest(
        req.slotId(),
        out.resourceName(),
        out.credentials(),
        req.instance() == null ? null : req.instance().endpoint(),
        req.instance());
  }
}
