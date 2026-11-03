/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@JsonTypeName("mysql")
public class MysqlSeedSpec extends SeedSpec {
  @Schema(
      description =
          "SQL statements executed sequentially and independently (no transaction rollback) "
              + "inside the database at provision.")
  private final List<String> seedSql;

  public MysqlSeedSpec(@JsonProperty("seedSql") List<String> seedSql) {
    this.seedSql = normalizeSeedSql(seedSql);
  }

  @Override
  public String category() {
    return "mysql";
  }

  @Override
  public boolean isEmpty() {
    return seedSql.isEmpty();
  }

  @JsonProperty("seedSql")
  public List<String> seedSql() {
    return seedSql;
  }

  private static List<String> normalizeSeedSql(List<String> seedSql) {
    if (seedSql == null) {
      return List.of();
    }
    for (int i = 0; i < seedSql.size(); i++) {
      if (seedSql.get(i) == null) {
        throw new IllegalArgumentException("seedSql must not contain null elements: index=" + i);
      }
    }
    return List.copyOf(seedSql);
  }
}
