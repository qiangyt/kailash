/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuditEventView(
    Long id,
    String eventType,
    Instant occurredAt,
    String outcome,
    String slotId,
    String category,
    String callerApp,
    String callerRun,
    String operator,
    String triggerSource,
    String failureReason,
    Long durationMs,
    String resourceName,
    String snapshotId,
    Long slotLifetimeMs,
    JsonNode detail) {}
