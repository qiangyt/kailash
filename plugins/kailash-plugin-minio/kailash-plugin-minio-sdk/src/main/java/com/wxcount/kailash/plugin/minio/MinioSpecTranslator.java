/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.kailash.sdk.dto.ShellSpec;

public final class MinioSpecTranslator {
  private MinioSpecTranslator() {}

  public static ShellSpec toShellSpec(MinioSlotSpec spec) {
    String suffix =
        spec.bucket() == null ? null : MinioBucketSuffixValidator.validate(spec.bucket());
    return new ShellSpec(
        suffix, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  public static MinioSeedPayload toSeedPayload(MinioSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  public static MinioSeedPayload toSeedPayload(MinioSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new MinioSeedPayload(seed.entries());
  }
}
