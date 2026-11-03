/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;

final class MysqlConnectionRegistry {

  private static final int POOL_MAX_SIZE = 4;

  private static final long POOL_IDLE_TIMEOUT_MS = 60_000L;

  private final ConcurrentMap<InstanceHandle, JdbcTemplate> jdbcByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, JdbcTemplate> jdbcFactory;

  MysqlConnectionRegistry(Function<InstanceHandle, JdbcTemplate> jdbcFactory) {
    this.jdbcFactory = Objects.requireNonNull(jdbcFactory, "jdbcFactory");
  }

  JdbcTemplate jdbcFor(InstanceHandle instance) {
    return jdbcByInstance.computeIfAbsent(instance, k -> jdbcFactory.apply(instance));
  }

  InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new IllegalStateException(
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
  }

  static JdbcTemplate adminJdbcTemplate(InstanceHandle instance) {
    HikariConfig config = new HikariConfig();
    config.setPoolName("mysql-" + instance.name());
    config.setJdbcUrl(instance.endpoint());
    config.setUsername(instance.adminCredentials().username());
    config.setPassword(instance.adminCredentials().password());
    config.setMaximumPoolSize(POOL_MAX_SIZE);
    config.setMinimumIdle(0);
    config.setIdleTimeout(POOL_IDLE_TIMEOUT_MS);

    config.setConnectionTimeout(5000);
    config.addDataSourceProperty("connectTimeout", "5000");
    config.addDataSourceProperty("socketTimeout", "10000");
    JdbcTemplate jdbcTemplate = new JdbcTemplate(new HikariDataSource(config));
    jdbcTemplate.setQueryTimeout(5);
    return jdbcTemplate;
  }
}
