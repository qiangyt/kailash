/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

public enum KailashErrorCode implements StandardErrorCode {

  INVALID_ARGUMENT("KAILASH", 4001, "kailash.invalid_argument", 400),

  TENANT_NOT_FOUND("KAILASH", 4002, "kailash.tenant.not_found", 404),

  TENANT_ALREADY_EXISTS("KAILASH", 4005, "kailash.tenant.already_exists", 409),

  SERVICE_UNAVAILABLE("KAILASH", 4003, "kailash.service_unavailable", 503),

  INTERNAL_ERROR("KAILASH", 4004, "kailash.internal_error", 500);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  KailashErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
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
    for (KailashErrorCode c : values()) {
      ErrorCodeRegistry.register(c);
    }
  }
}
