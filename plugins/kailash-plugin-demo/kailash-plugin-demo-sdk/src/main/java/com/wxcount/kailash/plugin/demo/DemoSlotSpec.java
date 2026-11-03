/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

@JsonTypeName("demo")
public class DemoSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Free-form pass-through label carried in the spec; the driver does not act on it "
              + "(demonstrates a category-specific pass-through field).")
  private final String label;

  @Schema(description = "Optional seed: demo string entries delivered at provision.")
  @Valid
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category", defaultImpl = DemoSeedSpec.class)
  @JsonSubTypes(@Type(value = DemoSeedSpec.class, name = "demo"))
  private final DemoSeedSpec seed;

  public DemoSlotSpec(
      @JsonProperty("label") String label, @JsonProperty("seed") DemoSeedSpec seed) {
    this.label = label;
    this.seed = seed == null ? new DemoSeedSpec(java.util.List.of()) : seed;
  }

  @Override
  public String category() {
    return "demo";
  }

  @Override
  public String resourceName(String slotId) {
    return "demo-" + slotId;
  }

  @JsonProperty("label")
  public String label() {
    return label;
  }

  @Override
  @JsonProperty("seed")
  public DemoSeedSpec seed() {
    return seed;
  }
}
