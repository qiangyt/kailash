/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;

@JsonTypeName("rabbitmq")
public class RabbitmqSeedSpec extends SeedSpec {

  @Schema(
      description = "Exchange declarations (first pass of the fixed provision declaration order).")
  private final List<@Valid ExchangeDecl> exchanges;

  @Schema(
      description = "Queue declarations (second pass of the fixed provision declaration order).")
  private final List<@Valid QueueDecl> queues;

  @Schema(
      description =
          "Binding declarations with queue destinations (last pass of the fixed provision "
              + "declaration order).")
  private final List<@Valid BindingDecl> bindings;

  public RabbitmqSeedSpec(
      @JsonProperty("exchanges") List<ExchangeDecl> exchanges,
      @JsonProperty("queues") List<QueueDecl> queues,
      @JsonProperty("bindings") List<BindingDecl> bindings) {
    this.exchanges = exchanges == null ? List.of() : List.copyOf(exchanges);
    this.queues = queues == null ? List.of() : List.copyOf(queues);
    this.bindings = bindings == null ? List.of() : List.copyOf(bindings);
  }

  @Override
  public String category() {
    return "rabbitmq";
  }

  @Override
  public boolean isEmpty() {
    return exchanges.isEmpty() && queues.isEmpty() && bindings.isEmpty();
  }

  @JsonProperty("exchanges")
  public List<ExchangeDecl> exchanges() {
    return exchanges;
  }

  @JsonProperty("queues")
  public List<QueueDecl> queues() {
    return queues;
  }

  @JsonProperty("bindings")
  public List<BindingDecl> bindings() {
    return bindings;
  }

  public record ExchangeDecl(
      @NotBlank @JsonProperty("name") String name,
      @NotBlank @JsonProperty("type") String type,
      @JsonProperty("durable") boolean durable,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public ExchangeDecl {
      arguments = normalizeArguments(arguments);
    }
  }

  public record QueueDecl(
      @NotBlank @JsonProperty("name") String name,
      @JsonProperty("durable") boolean durable,
      @JsonProperty("exclusive") boolean exclusive,
      @JsonProperty("autoDelete") boolean autoDelete,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public QueueDecl {
      arguments = normalizeArguments(arguments);
    }
  }

  public record BindingDecl(
      @NotBlank @JsonProperty("source") String source,
      @NotBlank @JsonProperty("destination") String destination,
      @JsonProperty("routingKey") String routingKey,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public BindingDecl {
      routingKey = routingKey == null ? "" : routingKey;
      arguments = normalizeArguments(arguments);
    }
  }

  private static Map<String, Object> normalizeArguments(Map<String, Object> arguments) {
    if (arguments == null) {
      return Map.of();
    }
    for (Map.Entry<String, Object> entry : arguments.entrySet()) {
      if (entry.getValue() == null) {
        throw new IllegalArgumentException(
            "arguments must not contain null values: key=" + entry.getKey());
      }
    }
    return Map.copyOf(arguments);
  }
}
