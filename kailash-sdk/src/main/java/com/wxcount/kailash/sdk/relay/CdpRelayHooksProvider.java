/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

public interface CdpRelayHooksProvider {

  String category();

  CdpRelayHooks hooks();
}
