/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotErrorCodeTest {

  @Test
  void slotNotFound_codeAndHttpStatus() {
    assertEquals("SLOT-1001", SlotErrorCode.SLOT_NOT_FOUND.code());
    assertEquals(404, SlotErrorCode.SLOT_NOT_FOUND.httpStatus());
    assertEquals("kailash.slot.not_found", SlotErrorCode.SLOT_NOT_FOUND.messageKey());
  }

  @Test
  void slotStateConflict_codeAndHttpStatus() {
    assertEquals("SLOT-1002", SlotErrorCode.SLOT_STATE_CONFLICT.code());
    assertEquals(409, SlotErrorCode.SLOT_STATE_CONFLICT.httpStatus());
  }

  @Test
  void unknownCategory_codeAndHttpStatus() {
    assertEquals("SLOT-1003", SlotErrorCode.UNKNOWN_CATEGORY.code());
    assertEquals(400, SlotErrorCode.UNKNOWN_CATEGORY.httpStatus());
  }

  @Test
  void provisionFailed_codeAndHttpStatus() {
    assertEquals("SLOT-1004", SlotErrorCode.PROVISION_FAILED.code());
    assertEquals(500, SlotErrorCode.PROVISION_FAILED.httpStatus());
  }

  @Test
  void snapshotNotFound_codeAndHttpStatus() {
    assertEquals("SLOT-1018", SlotErrorCode.SNAPSHOT_NOT_FOUND.code());
    assertEquals(404, SlotErrorCode.SNAPSHOT_NOT_FOUND.httpStatus());
    assertEquals("kailash.slot.snapshot_not_found", SlotErrorCode.SNAPSHOT_NOT_FOUND.messageKey());
  }

  @Test
  void snapshotAgentUnavailable_codeAndHttpStatus() {

    assertEquals("SLOT-1021", SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE.code());
    assertEquals(409, SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE.httpStatus());
    assertEquals(
        "kailash.slot.snapshot_agent_unavailable",
        SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE.messageKey());
  }

  @Test
  void snapshotQuotaExceeded_codeAndHttpStatus() {
    assertEquals("SLOT-1019", SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED.code());
    assertEquals(400, SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED.httpStatus());
    assertEquals(
        "kailash.slot.snapshot_quota_exceeded", SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED.messageKey());
  }

  @Test
  void allCodesRegisteredViaStaticBlock() {

    SlotErrorCode.values();
    assertTrue(ErrorCodeRegistry.isRegistered(SlotErrorCode.SLOT_NOT_FOUND.code()));
    assertTrue(ErrorCodeRegistry.isRegistered(SlotErrorCode.PROVISION_FAILED.code()));
  }

  @Test
  void placementConflictPreservesRawMessage() {
    org.assertj.core.api.Assertions.assertThat(
            SlotErrorCode.SLOT_PLACEMENT_CONFLICT.preserveRawMessage())
        .isTrue();
  }

  @Test
  void probeLogsUnsupported_codeAndHttpStatus() {
    assertEquals("SLOT-1023", SlotErrorCode.PROBE_LOGS_UNSUPPORTED.code());
    assertEquals(501, SlotErrorCode.PROBE_LOGS_UNSUPPORTED.httpStatus());
    assertEquals(
        "kailash.slot.probe_logs_unsupported", SlotErrorCode.PROBE_LOGS_UNSUPPORTED.messageKey());
  }

  @Test
  void forceDropRequired_codeAndHttpStatus() {

    assertEquals("SLOT-1024", SlotErrorCode.FORCE_DROP_REQUIRED.code());
    assertEquals(400, SlotErrorCode.FORCE_DROP_REQUIRED.httpStatus());
    assertEquals(
        "kailash.slot.force_drop_required", SlotErrorCode.FORCE_DROP_REQUIRED.messageKey());
  }
}
