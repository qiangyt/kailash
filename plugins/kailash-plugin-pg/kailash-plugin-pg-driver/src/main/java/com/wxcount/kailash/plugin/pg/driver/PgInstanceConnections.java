/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;

@Slf4j
final class PgInstanceConnections {

  private static final int POOL_MAX_SIZE = 4;

  private static final long POOL_IDLE_TIMEOUT_MS = 60_000L;

  private final ConcurrentMap<InstanceHandle, JdbcTemplate> jdbcByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, JdbcTemplate> jdbcFactory;

  PgInstanceConnections(Function<InstanceHandle, JdbcTemplate> jdbcFactory) {
    this.jdbcFactory = Objects.requireNonNull(jdbcFactory, "jdbcFactory");
  }

  JdbcTemplate forInstance(InstanceHandle instance) {
    return jdbcByInstance.computeIfAbsent(
        instance,
        k -> {
          JdbcTemplate jdbc = jdbcFactory.apply(k);
          log.info("[pg-driver] new admin connection pool for instance={}", k.name());
          return jdbc;
        });
  }

  static InstanceHandle requireShellInstance(ShellRequest req) {
    if (req.instance() == null) {
      throw new IllegalStateException(
          "slot " + req.slotId() + " has no bound instance (pre-instance-pool slot?)");
    }
    return req.instance();
  }

  static JdbcTemplate adminJdbcTemplate(InstanceHandle instance) {
    HikariConfig config = new HikariConfig();
    config.setPoolName("pg-" + instance.name());
    config.setJdbcUrl(instance.endpoint());
    config.setUsername(instance.adminCredentials().username());
    config.setPassword(instance.adminCredentials().password());
    config.setMaximumPoolSize(POOL_MAX_SIZE);
    config.setMinimumIdle(0);
    config.setIdleTimeout(POOL_IDLE_TIMEOUT_MS);

    config.setConnectionTimeout(5000);
    config.addDataSourceProperty("connectTimeout", "5");
    config.addDataSourceProperty("socketTimeout", "10");
    JdbcTemplate jdbcTemplate = new JdbcTemplate(new HikariDataSource(config));
    jdbcTemplate.setQueryTimeout(5);
    return jdbcTemplate;
  }
}
