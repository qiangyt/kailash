/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Set;

public record InstanceHealth(boolean up, String detail, Set<String> discoveredContexts) {

  public InstanceHealth {
    discoveredContexts = discoveredContexts == null ? Set.of() : Set.copyOf(discoveredContexts);
  }

  public static InstanceHealth up(String detail) {
    return new InstanceHealth(true, detail, Set.of());
  }

  public static InstanceHealth up(String detail, Set<String> discoveredContexts) {
    return new InstanceHealth(true, detail, discoveredContexts);
  }

  public static InstanceHealth down(String detail) {
    return new InstanceHealth(false, detail, Set.of());
  }
}
