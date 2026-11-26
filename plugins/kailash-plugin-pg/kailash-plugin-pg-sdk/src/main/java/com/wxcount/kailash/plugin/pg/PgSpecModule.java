/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

/**
 * PG plugin DTO registration (ServiceLoader).
 *
 * <p>The translation overrides delegate to {@link PgSpecTranslator} - the suffix whitelist check is
 * moved forward to the translation step: an illegal suffix fails fast at the engine and never
 * reaches the driver, let alone the instance.
 */
public class PgSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return PgSlotSpec.class;
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return PgSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return PgSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return PgSpecTranslator.toShellSpec((PgSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return PgSpecTranslator.toSeedPayload((PgSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return PgSpecTranslator.toSeedPayload((PgSeedSpec) requestSeed);
  }

  @Override
  public String description() {
    return "A PostgreSQL database schema. Use when you need an isolated PG schema with its own account "
        + "for integration tests or experiments - one slot = a dedicated schema on a shared PG instance "
        + "+ a dedicated credential pair.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "postgresql", "schemaSuffix": "mytest", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: endpoint = the PG instance JDBC URL (jdbc:postgresql://<host>:<port>/<database>), resourceName = the schema name (kg_<8hex>_mytest), credentials.username/password = the dedicated account.
        Usage: connect to the PG at endpoint with the returned credentials - the URL pins search_path to your schema (options=-c search_path=<schema>,public), so unqualified SQL lands in your schema by default; if you decompose the URL into host/port/db, qualify table names or set search_path yourself.
        Notes: schemaSuffix is required; precreateResource omitted/true creates the schema (explicit false -> 400); pass createSchemaPrivilege: true to also get schema-create privilege (not granted by default); seed can carry create-table SQL, executed inside the schema on provision.""";
  }
}
