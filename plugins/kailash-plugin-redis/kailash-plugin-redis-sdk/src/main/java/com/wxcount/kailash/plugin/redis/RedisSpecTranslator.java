/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.sdk.dto.ShellSpec;

public final class RedisSpecTranslator {
  private RedisSpecTranslator() {}

  public static ShellSpec toShellSpec(RedisSlotSpec spec) {
    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  public static RedisSeedPayload toSeedPayload(RedisSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  public static RedisSeedPayload toSeedPayload(RedisSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RedisSeedPayload(seed.entries());
  }
}
