/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

public enum AgentErrorCode implements StandardErrorCode {

  AGENT_OPERATION_TIMEOUT("AGENT", 1001, "kailash.agent.operation_timeout", 503),

  AGENT_OPERATION_CONFLICT("AGENT", 1002, "kailash.agent.operation_conflict", 409);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  AgentErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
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
    for (AgentErrorCode code : values()) {
      ErrorCodeRegistry.register(code);
    }
  }
}
