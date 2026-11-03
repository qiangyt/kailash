/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import java.util.Objects;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

public record CommandDecision(
    Action action, JsonNode rewrittenParams, ObjectNode synthesizedResult, String errorMessage) {

  public enum Action {

    PASS_THROUGH,

    PASS_WITH_REWRITE,

    SYNTHESIZE,

    REJECT
  }

  public static CommandDecision passThrough() {
    return new CommandDecision(Action.PASS_THROUGH, null, null, null);
  }

  public static CommandDecision passWithRewrite(JsonNode params) {
    Objects.requireNonNull(params, "passWithRewrite must carry new params");
    return new CommandDecision(Action.PASS_WITH_REWRITE, params.deepCopy(), null, null);
  }

  public static CommandDecision synthesize(ObjectNode result) {
    Objects.requireNonNull(result, "synthesize must carry a synthesized result");
    return new CommandDecision(Action.SYNTHESIZE, null, result, null);
  }

  public static CommandDecision reject(String message) {
    Objects.requireNonNull(message, "reject must carry an error message");
    return new CommandDecision(Action.REJECT, null, null, message);
  }
}
