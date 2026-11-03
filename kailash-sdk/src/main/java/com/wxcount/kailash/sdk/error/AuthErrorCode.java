/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

public enum AuthErrorCode implements StandardErrorCode {

  UNAUTHENTICATED("AUTH", 1001, "kailash.auth.unauthenticated", 401),

  BAD_CREDENTIALS("AUTH", 1002, "kailash.auth.bad_credentials", 401),

  TOKEN_EXPIRED("AUTH", 1003, "kailash.auth.token_expired", 401),

  FORBIDDEN("AUTH", 1004, "kailash.auth.forbidden", 403),

  USER_NOT_FOUND("AUTH", 1005, "kailash.auth.user_not_found", 404),

  USERNAME_TAKEN("AUTH", 1006, "kailash.auth.username_taken", 409),

  USER_HAS_ACTIVE_SLOTS("AUTH", 1007, "kailash.auth.user_has_active_slots", 409),

  INVALID_OLD_PASSWORD("AUTH", 1009, "kailash.auth.invalid_old_password", 400),

  NICKNAME_TAKEN("AUTH", 1010, "kailash.auth.nickname_taken", 409),

  MODE_EXTERNAL("AUTH", 1011, "kailash.auth.mode_external", 501),

  USER_HAS_SNAPSHOTS("AUTH", 1012, "kailash.auth.user_has_snapshots", 409);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  AuthErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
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
    for (AuthErrorCode c : values()) {
      ErrorCodeRegistry.register(c);
    }
  }
}
