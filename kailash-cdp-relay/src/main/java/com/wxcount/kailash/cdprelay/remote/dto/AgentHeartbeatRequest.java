/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;

public record AgentHeartbeatRequest(@NotEmpty @Valid List<AgentInstanceHealth> instances) {

  public record AgentInstanceHealth(
      @NotBlank @Size(max = 64) String name,
      @NotBlank @Size(max = 64) String category,
      @NotNull Boolean healthy,
      Set<String> discoveredContexts) {}
}
