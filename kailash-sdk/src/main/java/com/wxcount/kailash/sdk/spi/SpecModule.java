/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;

public interface SpecModule {

  Class<? extends SlotSpec> slotSpecType();

  default Class<? extends SeedSpec> seedSpecType() {
    return null;
  }

  default ShellSpec toShellSpec(SlotSpec spec) {
    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  default SeedPayload toSeedPayload(SlotSpec spec) {
    return null;
  }

  default SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    return null;
  }

  String description();

  String usage();
}
