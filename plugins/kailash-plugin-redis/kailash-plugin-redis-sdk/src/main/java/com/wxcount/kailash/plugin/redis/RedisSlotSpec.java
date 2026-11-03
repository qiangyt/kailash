/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonTypeName("redis")
public class RedisSlotSpec extends SlotSpec {

  @Schema(description = "Optional seed: key/value entries loaded into the db at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RedisSeedSpec.class)
  @JsonSubTypes(@Type(value = RedisSeedSpec.class, name = "redis"))
  private final RedisSeedSpec seed;

  public RedisSlotSpec(@JsonProperty("seed") RedisSeedSpec seed) {
    this.seed = seed;
  }

  @Override
  public String category() {
    return "redis";
  }

  @Override
  public String resourceName(String slotId) {
    return "redis-db-" + slotId;
  }

  @Override
  @JsonProperty("seed")
  public RedisSeedSpec seed() {
    return seed;
  }
}
