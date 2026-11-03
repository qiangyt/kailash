/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.sdk.dto.ShellSpec;

public final class MysqlSpecTranslator {
  private MysqlSpecTranslator() {}

  public static ShellSpec toShellSpec(MysqlSlotSpec spec) {
    String suffix =
        spec.databaseName() == null || spec.databaseName().isEmpty()
            ? null
            : MysqlIdentifierValidator.validateSuffix(spec.databaseName());
    return new ShellSpec(
        suffix,
        spec.precreateResource(),
        spec.requestedCredentials(),
        spec.version(),
        spec.createSchemaPrivilege(),
        null);
  }

  public static MysqlSeedPayload toSeedPayload(MysqlSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  public static MysqlSeedPayload toSeedPayload(MysqlSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new MysqlSeedPayload(seed.seedSql());
  }
}
