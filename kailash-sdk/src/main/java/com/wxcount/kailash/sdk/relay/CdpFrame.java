/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import tools.jackson.databind.JsonNode;

public record CdpFrame(JsonNode raw) {

  public boolean isCommand() {
    return raw.has("id");
  }

  public long id() {
    return raw.path("id").asLong();
  }

  public String method() {
    return raw.path("method").asString(null);
  }

  public JsonNode params() {
    return raw.path("params");
  }

  public String sessionId() {
    return raw.path("sessionId").asString(null);
  }

  public boolean isEvent() {
    return !isCommand();
  }
}
