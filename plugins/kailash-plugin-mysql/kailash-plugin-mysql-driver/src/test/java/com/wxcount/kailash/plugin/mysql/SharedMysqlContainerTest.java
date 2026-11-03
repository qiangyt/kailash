/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.plugin.mysql.driver.SharedMysqlContainer;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SharedMysqlContainerTest {

  @AfterAll
  void tearDown() {

    SharedMysqlContainer.getInstance().stop();
  }

  @Test
  void sharedMysql_startsAndConnects() throws Exception {
    SharedMysqlContainer container = SharedMysqlContainer.getInstance();
    container.start();

    assertThat(container.getEndpoint()).startsWith("jdbc:mysql://");
    assertThat(container.getEndpoint()).endsWith("/");

    DataSource dataSource = container.getDataSource();
    assertThat(dataSource).isNotNull();

    try (Connection conn = dataSource.getConnection();
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("SELECT 1")) {
      assertThat(rs.next()).isTrue();
      assertThat(rs.getInt(1)).isEqualTo(1);
    }

    try (Connection conn = dataSource.getConnection();
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("SELECT @@max_connections")) {
      assertThat(rs.next()).isTrue();
      assertThat(rs.getInt(1)).isEqualTo(300);
    }
  }

  @Test
  void start_isIdempotent_reusesRunningContainer() {
    SharedMysqlContainer container = SharedMysqlContainer.getInstance();
    container.start();
    String endpointAfterFirstStart = container.getEndpoint();
    DataSource dataSourceAfterFirstStart = container.getDataSource();

    container.start();
    String endpointAfterSecondStart = container.getEndpoint();

    assertThat(endpointAfterFirstStart).isEqualTo(endpointAfterSecondStart);
    assertThat(container.getDataSource()).isSameAs(dataSourceAfterFirstStart);
  }
}
