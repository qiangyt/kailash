/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import java.util.Set;

public interface SlotRewriteContext {

  String slotId();

  String contextId();

  Set<String> allowedTargetIds();

  Set<String> allowedSessionIds();
}
