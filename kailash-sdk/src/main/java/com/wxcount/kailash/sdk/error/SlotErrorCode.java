/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

public enum SlotErrorCode implements StandardErrorCode {

  SLOT_NOT_FOUND("SLOT", 1001, "kailash.slot.not_found", 404),

  SLOT_STATE_CONFLICT("SLOT", 1002, "kailash.slot.state_conflict", 409),

  UNKNOWN_CATEGORY("SLOT", 1003, "kailash.slot.unknown_category", 400),

  PROVISION_FAILED("SLOT", 1004, "kailash.slot.provision_failed", 500),

  DEPROVISION_FAILED("SLOT", 1005, "kailash.slot.deprovision_failed", 500),

  SNAPSHOT_FAILED("SLOT", 1006, "kailash.slot.snapshot_failed", 500),

  RESTORE_FAILED("SLOT", 1007, "kailash.slot.restore_failed", 500),

  CATEGORY_DISABLED("SLOT", 1008, "kailash.slot.category_disabled", 400),

  CATEGORY_NOT_FOUND("SLOT", 1009, "kailash.slot.category_not_found", 404),

  NO_AVAILABLE_INSTANCE("SLOT", 1010, "kailash.slot.no_available_instance", 503),

  INSTANCE_VERSION_UNSUPPORTED("SLOT", 1011, "kailash.slot.instance_version_unsupported", 400),

  INSTANCE_UNREACHABLE("SLOT", 1012, "kailash.slot.instance_unreachable", 400),

  INSTANCE_HAS_ACTIVE_SLOTS("SLOT", 1013, "kailash.slot.instance_has_active_slots", 409),

  INSTANCE_NOT_FOUND("SLOT", 1014, "kailash.slot.instance_not_found", 404),

  NO_CAPACITY("SLOT", 1015, "kailash.slot.no_capacity", 503),

  SLOT_TTL_EXPIRED("SLOT", 1016, "kailash.slot.ttl_expired", 410),

  SLOT_TRANSITIONAL("SLOT", 1017, "kailash.slot.transitional", 409),

  SNAPSHOT_NOT_FOUND("SLOT", 1018, "kailash.slot.snapshot_not_found", 404),

  SNAPSHOT_QUOTA_EXCEEDED("SLOT", 1019, "kailash.slot.snapshot_quota_exceeded", 400),

  TEMPLATE_DISTRIBUTION_UNSUPPORTED(
      "SLOT", 1020, "kailash.snapshot.template_distribution_unsupported", 501),

  SNAPSHOT_AGENT_UNAVAILABLE("SLOT", 1021, "kailash.slot.snapshot_agent_unavailable", 409),

  SLOT_PLACEMENT_CONFLICT("SLOT", 1022, "kailash.slot.placement_conflict", 409) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  PROBE_LOGS_UNSUPPORTED("SLOT", 1023, "kailash.slot.probe_logs_unsupported", 501);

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
