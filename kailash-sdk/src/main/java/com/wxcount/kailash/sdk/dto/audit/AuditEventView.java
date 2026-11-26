/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

/**
 * Audit event view (audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.1 response
 * item) — the client-side projection of a {@code ka_audit_event} row.
 *
 * <p>{@code detail} is the structured object deserialized from the {@code detail_json} column (not
 * an escaped string,
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.1); the
 * field population conventions per event type are in
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §3.4 table —
 * non-applicable fields are null and omitted from JSON per {@code NON_NULL}.
 *
 * @param id event row primary key (the pagination-stable tie-breaking sort key)
 * @param eventType event type (the {@link com.wxcount.kailash.sdk.audit.AuditEventType} enum name)
 * @param occurredAt when the event occurred (UTC)
 * @param outcome outcome ({@code SUCCESS} / {@code FAILURE})
 * @param slotId the associated slot business key; {@code null} for category-level events
 * @param category slot category; may be {@code null}
 * @param callerApp caller application name; may be {@code null}
 * @param callerRun caller run batch id; may be {@code null}
 * @param operator the operator (authenticated username; {@code system} for sweeper reclamation)
 * @param triggerSource trigger source (the {@link com.wxcount.kailash.sdk.audit.TriggerSource} enum
 *     name)
 * @param failureReason failure reason; {@code null} for non-FAILURE events
 * @param durationMs operation duration in milliseconds; may be {@code null}
 * @param resourceName the underlying resource name; may be {@code null}
 * @param snapshotId the associated snapshot business key; {@code null} for non-snapshot events
 * @param slotLifetimeMs slot lifetime in milliseconds; filled only on RELEASE/SUCCESS rows
 * @param detail open JSON details (a structured object); may be {@code null}
 * @author kailash-sdk
 * @since 1.0
 */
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
