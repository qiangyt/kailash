/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@JsonTypeName("demo")
public class DemoSeedSpec extends SeedSpec {

  @Schema(description = "Demo string entries delivered at provision.")
  private final List<String> entries;

  public DemoSeedSpec(@JsonProperty("entries") List<String> entries) {
    this.entries = normalizeEntries(entries);
  }

  @Override
  public String category() {
    return "demo";
  }

  @Override
  public boolean isEmpty() {
    return entries.isEmpty();
  }

  @JsonProperty("entries")
  public List<String> entries() {
    return entries;
  }

  private static List<String> normalizeEntries(List<String> entries) {
    if (entries == null) {
      return List.of();
    }
    for (int i = 0; i < entries.size(); i++) {
      if (entries.get(i) == null) {
        throw new IllegalArgumentException("entries must not contain null elements: index=" + i);
      }
    }
    return List.copyOf(entries);
  }
}
