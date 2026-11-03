/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.audit.AuditEventPage;
import com.wxcount.kailash.sdk.dto.audit.AuditEventView;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsResult;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;

public interface AuditApi {

  @SuppressWarnings("PMD.ExcessiveParameterList")
  AuditEventPage auditEvents(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort);

  List<AuditEventView> auditSlotHistory(String slotId);

  AuditStatsResult auditStats(String groupBy, Instant from, Instant to, String granularity);

  long auditPurge(Instant before);

  InputStream auditEventsExport(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      Instant from,
      Instant to);
}
