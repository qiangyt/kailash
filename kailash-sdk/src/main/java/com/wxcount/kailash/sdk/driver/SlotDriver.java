/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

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

public interface SlotDriver {

  String categoryId();

  List<String> supportedVersions();

  boolean requiresInstances();

  boolean requiresAdminCredentials();

  int maxCapacity();

  OptionalInt pickResourceSlot(Collection<String> existingResourceNames);

  InstanceHealth probeInstanceHealth(InstanceHandle instance);

  AcquireResult acquire(ShellRequest req);

  AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String snapshotRef);

  void provision(SeedRequest req, SeedPayload payload);

  void deprovision(ShellRequest req);

  String snapshot(ShellRequest req);

  void restoreSameNamespace(ShellRequest req, String snapshotRef);

  void restoreSameNamespace(SeedRequest req, String snapshotRef);

  void restoreCrossNamespace(ShellRequest req, String snapshotRef);

  void restoreCrossNamespace(SeedRequest req, String snapshotRef);

  ProbeResult.HealthProbe probeHealth(Slot slot);

  ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query);

  ProbeResult.StatsProbe probeStats(Slot slot);
}
