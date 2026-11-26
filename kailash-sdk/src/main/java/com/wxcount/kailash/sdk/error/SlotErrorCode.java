/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

/**
 * Slot lifecycle error codes (prefix SLOT, number range 1xxx).
 *
 * <p>The enum static block self-registers into {@link ErrorCodeRegistry}. The messageKey maps to an
 * i18n resource key and the message text is provided by the resource files (following the tangka
 * pattern — no Chinese message hardcoded inside the enum).
 */
public enum SlotErrorCode implements StandardErrorCode {

  /** The slot does not exist (404 Not Found). */
  SLOT_NOT_FOUND("SLOT", 1001, "kailash.slot.not_found", 404),

  /**
   * The slot state does not satisfy the operation's precondition (409 Conflict, does not self-heal
   * — e.g. calling provision again on a PROVISIONED slot, or disabling a category that still has
   * active slots).
   */
  SLOT_STATE_CONFLICT("SLOT", 1002, "kailash.slot.state_conflict", 409),

  /**
   * Unknown category (400 Bad Request, spec.category has no matching implementation in the driver
   * registry — e.g. a misspelled category name or an unmounted plugin).
   */
  UNKNOWN_CATEGORY("SLOT", 1003, "kailash.slot.unknown_category", 400),

  /**
   * Provision failed (500 Internal Server Error, an infrastructure error while allocating the
   * slot).
   */
  PROVISION_FAILED("SLOT", 1004, "kailash.slot.provision_failed", 500),

  /**
   * Deprovision failed (500 Internal Server Error, an infrastructure error while releasing the
   * slot).
   */
  DEPROVISION_FAILED("SLOT", 1005, "kailash.slot.deprovision_failed", 500),

  /** Snapshot failed (500 Internal Server Error, an error while snapshotting the slot state). */
  SNAPSHOT_FAILED("SLOT", 1006, "kailash.slot.snapshot_failed", 500),

  /**
   * Restore failed (500 Internal Server Error, an error while restoring the slot from a snapshot).
   */
  RESTORE_FAILED("SLOT", 1007, "kailash.slot.restore_failed", 500),

  /**
   * The category is disabled (400 Bad Request, rejected by the enablement precondition check at the
   * interaction entry point,
   * kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md §4.8).
   */
  CATEGORY_DISABLED("SLOT", 1008, "kailash.slot.category_disabled", 400),

  /**
   * The category does not exist (404 Not Found, the enable/disable endpoint called for an unknown
   * category, kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md
   * §4.8).
   */
  CATEGORY_NOT_FOUND("SLOT", 1009, "kailash.slot.category_not_found", 404),

  /**
   * No available instance (503 Service Unavailable, no healthy registered instance for the
   * category/version at acquire time).
   */
  NO_AVAILABLE_INSTANCE("SLOT", 1010, "kailash.slot.no_available_instance", 503),

  /**
   * The instance version is not supported by the resource category (400 Bad Request, the version
   * does not match the supportedVersions pattern when registering or selecting an instance).
   */
  INSTANCE_VERSION_UNSUPPORTED("SLOT", 1011, "kailash.slot.instance_version_unsupported", 400),

  /**
   * The instance is unreachable (400 Bad Request, the connectivity probe in the registration
   * validation chain failed).
   */
  INSTANCE_UNREACHABLE("SLOT", 1012, "kailash.slot.instance_unreachable", 400),

  /**
   * The instance still has active slots (409 Conflict, blocked by the delete-instance precondition
   * check).
   */
  INSTANCE_HAS_ACTIVE_SLOTS("SLOT", 1013, "kailash.slot.instance_has_active_slots", 409),

  /** The instance does not exist (404 Not Found). */
  INSTANCE_NOT_FOUND("SLOT", 1014, "kailash.slot.instance_not_found", 404),

  /**
   * Healthy instances exist but all are at full capacity (503 Service Unavailable, no candidates
   * left after the placement layer's capacity filter).
   */
  NO_CAPACITY("SLOT", 1015, "kailash.slot.no_capacity", 503),

  /**
   * The slot TTL has expired (410 Gone, on the chrome CDP relay handshake/discovery endpoints —
   * release physically deletes the row and there is no "released" tombstone state (a deleted row is
   * expressed as a 404 on the same path), so 410 carries the "row still there but past its time"
   * window before the sweeper reclaims it — on expiry the sweeper reclaims automatically by reusing
   * release).
   */
  SLOT_TTL_EXPIRED("SLOT", 1016, "kailash.slot.ttl_expired", 410),

  /**
   * The slot is in a transitional state (409 Conflict, self-heals once the in-flight IO completes;
   * the client may retry later). Deliberately a separate code from {@link #SLOT_STATE_CONFLICT}:
   * the latter means the state does not satisfy the precondition and never self-heals
   * (kailash/docs/superpowers/specs/2026-09-19-kailash-meta-db-short-tx-design.md §2.3).
   */
  SLOT_TRANSITIONAL("SLOT", 1017, "kailash.slot.transitional", 409),

  /**
   * The snapshot does not exist (404 Not Found, the operation referenced a nonexistent snapshotId —
   * the snapshot lookup in restore / acquire-with-snapshot came up empty: the snapshot was already
   * explicitly DELETEd, or the id is mistyped). Deliberately a separate code from {@link
   * #SLOT_NOT_FOUND}: that one refers to a missing ka_slot row, this one to a missing ka_snapshot
   * row — when the slot is not lost and only the snapshot is, the error does not answer the wrong
   * question.
   */
  SNAPSHOT_NOT_FOUND("SLOT", 1018, "kailash.slot.snapshot_not_found", 404),

  /**
   * Snapshot quota exceeded (400 Bad Request, the per-owner count/byte quota or the global byte
   * quota re-check blocks snapshot creation
   * (kailash/docs/superpowers/specs/2026-10-08-kailash-acquire-with-snapshot-design.md D3);
   * creation is only rejected, never automatically evicted — the message guides deleting old
   * snapshots).
   */
  SNAPSHOT_QUOTA_EXCEEDED("SLOT", 1019, "kailash.slot.snapshot_quota_exceeded", 400),

  /**
   * Snapshot template distribution is not supported by the category (501 Not Implemented, when
   * acquire carries a snapshotId and the category's driver explicitly declares no cross-namespace
   * distribution capability — currently only chrome/hatchet, unsupported by design (the other seven
   * have cross restore implemented). The {@link UnsupportedOperationException} thrown by the driver
   * is caught and translated into this code by the engine orchestration layer instead of bubbling
   * up raw into the 500 fallback ("unsupported" disguised as "internal error")).
   */
  TEMPLATE_DISTRIBUTION_UNSUPPORTED(
      "SLOT", 1020, "kailash.snapshot.template_distribution_unsupported", 501),

  /**
   * No available instance on the snapshot's owning side (409 Conflict, no candidates remain after
   * the agent affinity filter in acquire-with-snapshotId placement — control plane/data plane
   * separation phase 3 Task 7, BYOC design spec §8.1 placement constraint: a snapshot must be
   * routed back to its owning side (an AGENT snapshot is limited to the same agent instance / a
   * LOCAL snapshot to control-plane-owned instances); when all candidates are filtered out the
   * request is explicitly rejected rather than switched to another host. Deliberately a separate
   * code and state from {@link #NO_CAPACITY} (503, "healthy instances exist but all are at full
   * capacity"): this code means "no candidate instance exists on the owning side at all" —
   * waiting/scaling does not self-heal, and the error message guides verifying the registration and
   * ownership of the instance on the snapshot's owning side).
   */
  SNAPSHOT_AGENT_UNAVAILABLE("SLOT", 1021, "kailash.slot.snapshot_agent_unavailable", 409),

  /**
   * Placement conflict (409 Conflict, a new failure class of the multitenant placement pipeline —
   * multitenancy and placement design
   * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §5 (7)/§9:
   * the site sequence is exhausted with the PROVIDER fallback disabled / the credential group's
   * bound instance is unavailable (§5.4 no cross-site migration) / the PROVIDER quota is exhausted
   * (§7 hard cap) / PROVIDER snapshot with the fallback disabled (§7 forbids everything including
   * snapshots). Deliberately a separate code and state from {@link #NO_CAPACITY} (503, the existing
   * capacity contract of "healthy instances exist but all are at full capacity"): this code means
   * "rejected by placement policy" — waiting/scaling does not necessarily self-heal (disabling the
   * fallback requires changing the tenant policy, a group binding requires the instance to recover
   * or be reorganized, and a quota requires release or a raise).
   *
   * <p><b>preserveRawMessage = keep the original message (the delivery channel for the §9 "message
   * distinction")</b>: one messageKey carries four rejection reasons, and the concrete reason
   * (bound instance name / tenant ID / quota numbers / snapshot-owning pool) is only composed into
   * a sentence at the throw site — i18n templates cannot parameterize every case, so per the
   * framework {@code ErrorCode#preserveRawMessage()} semantics the raw message is preserved and
   * emitted directly in the response body (client-side localization reproduces it from the
   * messageKey), so the four reasons are distinguishable on the REST surface — PlacementConflictIT
   * pins the key message phrases for each reason.
   */
  SLOT_PLACEMENT_CONFLICT("SLOT", 1022, "kailash.slot.placement_conflict", 409) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * Log probing is not supported by the category (501 Not Implemented, the driver explicitly
   * declares that logs have no semantics — currently only chrome: a browser context has no concept
   * of logs, so {@code probeLogs} always throws {@link UnsupportedOperationException}). Following
   * the translation precedent of {@link #TEMPLATE_DISTRIBUTION_UNSUPPORTED} (1020): the driver's
   * UOE is caught by the probe facade and translated into this code instead of bubbling up raw into
   * the 500 fallback ("unsupported" disguised as "internal error"); detail carries the category and
   * the driver's original error.
   */
  PROBE_LOGS_UNSUPPORTED("SLOT", 1023, "kailash.slot.probe_logs_unsupported", 501),

  /**
   * This category does not support forceDrop=false release (400 Bad Request, redis-pinned /
   * redis-ns delivery decision 34, workspace
   * docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md §4): the data of these two
   * categories is carried through Camellia proxy routing (pinned = a pinned db slot number / ns = a
   * slotId prefix domain), and forceDrop=false deletes only the slot row without tearing down the
   * backend resource — the leftover data then has no slot row to belong to (orphan data). The
   * release entry point rejects both categories with 400 before any cleanup action (bridge teardown
   * / row delete / audit), leaving the row state untouched; every valid release must clean up
   * completely (forceDrop=true). Pre-existing categories (direct redis etc.) are unaffected.
   */
  FORCE_DROP_REQUIRED("SLOT", 1024, "kailash.slot.force_drop_required", 400);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  SlotErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
    this.modulePrefix = modulePrefix;
    this.sequence = sequence;
    this.messageKey = messageKey;
    this.httpStatus = httpStatus;
  }

  @Override
  public String modulePrefix() {
    return modulePrefix;
  }

  @Override
  public int sequence() {
    return sequence;
  }

  @Override
  public String messageKey() {
    return messageKey;
  }

  @Override
  public int httpStatus() {
    return httpStatus;
  }

  static {
    for (SlotErrorCode c : values()) {
      ErrorCodeRegistry.register(c);
    }
  }
}
