/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;

public record SlotCredentials(String username, String password, String token) {

  public SlotCredentials {
    boolean hasUserPass = username != null && password != null;
    boolean hasToken = token != null;
    if (hasUserPass == hasToken) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "credentials must contain exactly one group: username+password or token");
    }
  }

  @Override
  public String toString() {
    return "SlotCredentials(username="
        + (username == null ? null : "***")
        + ", password="
        + (password == null ? null : "***")
        + ", token="
        + (token == null ? null : "***")
        + ")";
  }
}
