/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

@JsonTypeName("elasticsearch")
public class EsSeedSpec extends SeedSpec {
  @Schema(description = "Documents (arbitrary field maps) indexed into the index at provision.")
  private final List<Map<String, Object>> seedDocs;

  public EsSeedSpec(@JsonProperty("seedDocs") List<Map<String, Object>> seedDocs) {
    this.seedDocs = seedDocs == null ? List.of() : seedDocs;
  }

  @Override
  public String category() {
    return "elasticsearch";
  }

  @Override
  public boolean isEmpty() {
    return seedDocs() == null || seedDocs().isEmpty();
  }

  @JsonProperty("seedDocs")
  public List<Map<String, Object>> seedDocs() {
    return seedDocs;
  }
}
