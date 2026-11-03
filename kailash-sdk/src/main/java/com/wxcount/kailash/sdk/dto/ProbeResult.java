/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@SuppressWarnings("PMD.MissingStaticMethodInNonInstantiatableClass")
public final class ProbeResult {

  private ProbeResult() {}

  public record HealthProbe(
      String slotId, SlotStatus status, String healthDetail, Instant probedAt) {}

  public record LogsProbe(
      String slotId, int page, int size, long total, List<Map<String, Object>> entries) {}

  public record StatsProbe(
      String slotId, long docCount, String sizeBytes, Map<String, Object> extra) {}
}
