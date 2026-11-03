/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;

@JsonTypeName("postgresql")
public class PgSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Required schema name suffix; the driver derives the full schema name "
              + "kg_<8hex>_<suffix> (underscore variant - PG unquoted identifiers exclude hyphens).")
  @NotBlank
  private final String schemaSuffix;

  @Schema(description = "Optional seed: SQL statements executed inside the schema at provision.")
  @Valid
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category", defaultImpl = PgSeedSpec.class)
  @JsonSubTypes(@Type(value = PgSeedSpec.class, name = "postgresql"))
  private final PgSeedSpec seed;

  @Schema(
      description =
          "Tri-state: true grants database-level CREATE (GRANT CREATE ON DATABASE) so the slot "
              + "role can create its own schemas; default not granted (least privilege).")
  private final Boolean createSchemaPrivilege;

  public PgSlotSpec(
      @JsonProperty("schemaSuffix") String schemaSuffix,
      @JsonProperty("seed") PgSeedSpec seed,
      @JsonProperty("createSchemaPrivilege") Boolean createSchemaPrivilege) {
    this.schemaSuffix = schemaSuffix;
    this.seed = seed == null ? new PgSeedSpec(List.of()) : seed;
    this.createSchemaPrivilege = createSchemaPrivilege;
  }

  public PgSlotSpec(String schemaSuffix, PgSeedSpec seed) {
    this(schemaSuffix, seed, null);
  }

  @Override
  public String category() {
    return "postgresql";
  }

  @Override
  public String resourceName(String slotId) {
    return "pg-pending-" + slotId;
  }

  @JsonProperty("schemaSuffix")
  public String schemaSuffix() {
    return schemaSuffix;
  }

  @Override
  @JsonProperty("seed")
  public PgSeedSpec seed() {
    return seed;
  }

  @JsonProperty("createSchemaPrivilege")
  public Boolean createSchemaPrivilege() {
    return createSchemaPrivilege;
  }
}
