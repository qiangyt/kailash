/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonTypeName("redis-pinned")
public class RedisPinnedSlotSpec extends SlotSpec {

  @Schema(description = "Optional seed: key/value entries loaded through the proxy at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RedisPinnedSeedSpec.class)
  @JsonSubTypes(@Type(value = RedisPinnedSeedSpec.class, name = "redis-pinned"))
  private final RedisPinnedSeedSpec seed;

  public RedisPinnedSlotSpec(@JsonProperty("seed") RedisPinnedSeedSpec seed) {
    this.seed = seed;
  }

  @Override
  public String category() {
    return "redis-pinned";
  }

  @Override
  public String resourceName(String slotId) {
    return "redis-pinned-db-" + slotId;
  }

  @Override
  @JsonProperty("seed")
  public RedisPinnedSeedSpec seed() {
    return seed;
  }
}
