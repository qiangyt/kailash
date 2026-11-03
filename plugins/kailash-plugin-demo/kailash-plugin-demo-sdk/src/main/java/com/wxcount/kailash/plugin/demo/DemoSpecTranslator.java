/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.wxcount.kailash.sdk.dto.ShellSpec;

public final class DemoSpecTranslator {
  private DemoSpecTranslator() {}

  public static ShellSpec toShellSpec(DemoSlotSpec spec) {
    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  public static DemoSeedPayload toSeedPayload(DemoSlotSpec spec) {
    if (spec.seed() == null || spec.seed().isEmpty()) {
      return null;
    }
    return new DemoSeedPayload(spec.seed().entries());
  }
}
