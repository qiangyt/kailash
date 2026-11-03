/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.sdk.dto.ShellSpec;

public final class RabbitmqSpecTranslator {
  private RabbitmqSpecTranslator() {}

  public static ShellSpec toShellSpec(RabbitmqSlotSpec spec) {
    String suffix =
        spec.vhostName() == null || spec.vhostName().isEmpty()
            ? null
            : RabbitmqIdentifierValidator.validateSuffix(spec.vhostName());
    return new ShellSpec(
        suffix, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  public static RabbitmqSeedPayload toSeedPayload(RabbitmqSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  public static RabbitmqSeedPayload toSeedPayload(RabbitmqSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RabbitmqSeedPayload(seed.exchanges(), seed.queues(), seed.bindings());
  }
}
