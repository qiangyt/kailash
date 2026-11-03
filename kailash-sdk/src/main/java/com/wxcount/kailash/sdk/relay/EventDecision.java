/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import java.util.Objects;
import tools.jackson.databind.JsonNode;

public record EventDecision(Action action, JsonNode rewrittenParams) {

  public enum Action {

    FORWARD,

    FORWARD_WITH_REWRITE,

    DROP
  }

  public static EventDecision forward() {
    return new EventDecision(Action.FORWARD, null);
  }

  public static EventDecision forwardWithRewrite(JsonNode params) {
    Objects.requireNonNull(params, "forwardWithRewrite must carry new params");
    return new EventDecision(Action.FORWARD_WITH_REWRITE, params.deepCopy());
  }

  public static EventDecision drop() {
    return new EventDecision(Action.DROP, null);
  }
}
