/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;

abstract class MinimalStubSlotDriver implements SlotDriver {

  private final String category;

  MinimalStubSlotDriver(String category) {
    this.category = category;
  }

  @Override
  public String categoryId() {
    return category;
  }

  @Override
  public List<String> supportedVersions() {
    return List.of();
  }

  @Override
  public boolean requiresInstances() {
    return true;
  }

  @Override
  public boolean requiresAdminCredentials() {
    return true;
  }

  @Override
  public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
    return OptionalInt.empty();
  }

  @Override
  public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
    return InstanceHealth.up("minimal stub driver");
  }

  @Override
  public int maxCapacity() {
    return 1;
  }

  @Override
  public AcquireResult acquire(ShellRequest req) {
    return new AcquireResult(null, req.resourceName());
  }

  @Override
  public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    throw new UnsupportedOperationException("minimal stub driver: not used in this test");
  }

  @Override
  public void provision(SeedRequest req, SeedPayload payload) {}

  @Override
  public void deprovision(ShellRequest req) {}

  @Override
  public String snapshot(ShellRequest req) {
    return "ref";
  }

  @Override
  public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
    throw new UnsupportedOperationException("minimal stub driver: not used in this test");
  }

  @Override
  public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    throw new UnsupportedOperationException("minimal stub driver: not used in this test");
  }

  @Override
  public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
    throw new UnsupportedOperationException("minimal stub driver: not used in this test");
  }

  @Override
  public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
    throw new UnsupportedOperationException("minimal stub driver: not used in this test");
  }

  @Override
  public ProbeResult.HealthProbe probeHealth(Slot slot) {
    return null;
  }

  @Override
  public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
    return null;
  }

  @Override
  public ProbeResult.StatsProbe probeStats(Slot slot) {
    return null;
  }
}
