/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record AgentRegisterRequest(@NotEmpty @Valid List<AgentInstanceSpec> instances) {

  public record AgentInstanceSpec(
      @NotBlank @Size(max = 64) String name,
      @NotBlank @Size(max = 64) String category,
      @Size(max = 32) String version,
      @NotBlank @Size(max = 1024) String endpoint,
      @Size(max = 1024) String managementUrl,
      @NotNull @Min(1) Integer capacity,
      @Size(max = 64) String site,
      Double weight) {}
}
