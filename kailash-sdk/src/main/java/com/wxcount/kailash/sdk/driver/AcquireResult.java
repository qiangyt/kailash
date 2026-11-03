/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.SlotCredentials;

public record AcquireResult(
    SlotCredentials credentials,
    String resourceName,
    String endpoint,
    String managementUrl,
    String channelPrefix) {

  public AcquireResult(SlotCredentials credentials, String resourceName) {
    this(credentials, resourceName, null, null, null);
  }

  public AcquireResult(
      SlotCredentials credentials, String resourceName, String endpoint, String managementUrl) {
    this(credentials, resourceName, endpoint, managementUrl, null);
  }
}
