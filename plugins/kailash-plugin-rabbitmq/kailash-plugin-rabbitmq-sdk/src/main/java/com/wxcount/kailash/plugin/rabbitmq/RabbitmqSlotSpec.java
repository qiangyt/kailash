/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

@JsonTypeName("rabbitmq")
public class RabbitmqSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Optional vhost name suffix (null/empty = driver derives a purely random kg-<8hex> "
              + "name); validated by the driver's identifier validator when provided.")
  private final String vhostName;

  @Schema(
      description =
          "Optional seed: declarative topology (exchanges/queues/bindings) declared at provision.")
  @Valid
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RabbitmqSeedSpec.class)
  @JsonSubTypes(@Type(value = RabbitmqSeedSpec.class, name = "rabbitmq"))
  private final RabbitmqSeedSpec seed;

  public RabbitmqSlotSpec(
      @JsonProperty("vhostName") String vhostName, @JsonProperty("seed") RabbitmqSeedSpec seed) {
    this.vhostName = vhostName;
    this.seed = seed == null ? new RabbitmqSeedSpec(null, null, null) : seed;
  }

  @Override
  public String category() {
    return "rabbitmq";
  }

  @Override
  public String resourceName(String slotId) {
    return "rabbitmq-pending-" + slotId;
  }

  @JsonProperty("vhostName")
  public String vhostName() {
    return vhostName;
  }

  @Override
  @JsonProperty("seed")
  public RabbitmqSeedSpec seed() {
    return seed;
  }
}
