/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@JsonTypeName("redis")
public class RedisSeedSpec extends SeedSpec {

  @Schema(description = "Key/value entries loaded into the db at provision.")
  private final List<SeedEntry> entries;

  public RedisSeedSpec(@JsonProperty("entries") List<SeedEntry> entries) {
    this.entries = entries == null ? List.of() : entries;
  }

  @Override
  public String category() {
    return "redis";
  }

  @Override
  public boolean isEmpty() {
    return entries().isEmpty();
  }

  @JsonProperty("entries")
  public List<SeedEntry> entries() {
    return entries;
  }

  public record SeedEntry(String key, byte[] value, Long ttlSeconds) {
    public SeedEntry {
      if (key == null || key.isEmpty()) {
        throw new BadRequestException(SystemErrorCode.INVALID_ARGUMENT, "key must not be blank");
      }
      if (value == null) {
        throw new BadRequestException(SystemErrorCode.INVALID_ARGUMENT, "value must not be null");
      }
    }
  }
}
