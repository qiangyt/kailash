/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.List;

@JsonTypeName("mysql")
public class MysqlSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Optional database name suffix (null/empty = driver derives a purely random kg-<8hex> "
              + "name); validated by the driver's identifier validator when provided.")
  private final String databaseName;

  @Schema(description = "Optional seed: SQL statements executed inside the database at provision.")
  @Valid
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = MysqlSeedSpec.class)
  @JsonSubTypes(@Type(value = MysqlSeedSpec.class, name = "mysql"))
  private final MysqlSeedSpec seed;

  @Schema(
      description =
          "Tri-state: true grants wildcard ALL privileges on kg-<hex>%.* so the slot user can "
              + "self-create and use databases; default not granted (least privilege).")
  private final Boolean createSchemaPrivilege;

  public MysqlSlotSpec(
      @JsonProperty("databaseName") String databaseName,
      @JsonProperty("seed") MysqlSeedSpec seed,
      @JsonProperty("createSchemaPrivilege") Boolean createSchemaPrivilege) {
    this.databaseName = databaseName;
    this.seed = seed == null ? new MysqlSeedSpec(List.of()) : seed;
    this.createSchemaPrivilege = createSchemaPrivilege;
  }

  public MysqlSlotSpec(String databaseName, MysqlSeedSpec seed) {
    this(databaseName, seed, null);
  }

  @Override
  public String category() {
    return "mysql";
  }

  @Override
  public String resourceName(String slotId) {
    return "mysql-pending-" + slotId;
  }

  @JsonProperty("databaseName")
  public String databaseName() {
    return databaseName;
  }

  @Override
  @JsonProperty("seed")
  public MysqlSeedSpec seed() {
    return seed;
  }

  @JsonProperty("createSchemaPrivilege")
  public Boolean createSchemaPrivilege() {
    return createSchemaPrivilege;
  }
}
