/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@JsonTypeName("redis-pinned")
public class RedisPinnedSeedSpec extends SeedSpec {

  @Schema(description = "Key/value entries loaded through the proxy at provision.")
  private final List<SeedEntry> entries;

  public RedisPinnedSeedSpec(@JsonProperty("entries") List<SeedEntry> entries) {
    this.entries = entries == null ? List.of() : entries;
  }

  @Override
  public String category() {
    return "redis-pinned";
  }

  @Override
  public int seedEntryCount() {
    return entries.size();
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
        throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "key must not be blank");
      }
      if (value == null) {
        throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "value must not be null");
      }
    }
  }
}
