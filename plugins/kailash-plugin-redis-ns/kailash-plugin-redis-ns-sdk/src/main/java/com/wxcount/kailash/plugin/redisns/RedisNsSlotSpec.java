/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonTypeName("redis-ns")
public class RedisNsSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Optional seed: logical key/value entries loaded through the proxy at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RedisNsSeedSpec.class)
  @JsonSubTypes(@Type(value = RedisNsSeedSpec.class, name = "redis-ns"))
  private final RedisNsSeedSpec seed;

  public RedisNsSlotSpec(@JsonProperty("seed") RedisNsSeedSpec seed) {
    this.seed = seed;
  }

  @Override
  public String category() {
    return "redis-ns";
  }

  @Override
  public String resourceName(String slotId) {
    return slotId;
  }

  @Override
  @JsonProperty("seed")
  public RedisNsSeedSpec seed() {
    return seed;
  }
}
