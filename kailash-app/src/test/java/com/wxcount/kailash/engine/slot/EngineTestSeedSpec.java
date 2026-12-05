/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedSpec;

@JsonTypeName("engine-test")
public class EngineTestSeedSpec extends SeedSpec {

  private final boolean empty;

  @JsonCreator
  public EngineTestSeedSpec(@JsonProperty("empty") boolean empty) {
    this.empty = empty;
  }

  @Override
  public String category() {
    return "engine-test";
  }

  @Override
  public int seedEntryCount() {
    return empty ? 0 : 1;
  }

  @Override
  @JsonProperty("empty")
  public boolean isEmpty() {
    return empty;
  }
}
