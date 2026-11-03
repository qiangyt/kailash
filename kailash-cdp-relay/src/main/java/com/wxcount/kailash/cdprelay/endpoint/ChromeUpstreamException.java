/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

final class ChromeUpstreamException extends RuntimeException {

  private final String detail;

  ChromeUpstreamException(String message, String detail, Throwable cause) {
    super(message, cause);
    this.detail = detail;
  }

  String detail() {
    return detail;
  }
}
