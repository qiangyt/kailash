/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.sdk.dto.ShellSpec;

public final class PgSpecTranslator {
  private PgSpecTranslator() {}

  public static ShellSpec toShellSpec(PgSlotSpec spec) {
    String suffix =
        spec.schemaSuffix() == null || spec.schemaSuffix().isEmpty()
            ? null
            : PgIdentifierValidator.validate(spec.schemaSuffix());
    return new ShellSpec(
        suffix,
        spec.precreateResource(),
        spec.requestedCredentials(),
        spec.version(),
        spec.createSchemaPrivilege(),
        null);
  }

  public static PgSeedPayload toSeedPayload(PgSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  public static PgSeedPayload toSeedPayload(PgSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new PgSeedPayload(seed.seedSql());
  }
}
