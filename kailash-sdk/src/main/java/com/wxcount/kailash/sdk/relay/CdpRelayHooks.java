/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

public interface CdpRelayHooks {

  @SuppressWarnings("PMD.UncommentedEmptyMethodBody")
  default void onConnect(SlotRewriteContext ctx) {}

  CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx);

  EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx);

  @SuppressWarnings("PMD.UncommentedEmptyMethodBody")
  default void onClose(SlotRewriteContext ctx) {}
}
