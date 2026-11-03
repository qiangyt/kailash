/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.plugin.pg.driver.SharedPgContainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SharedPgContainerTest {

  @AfterAll
  void tearDown() {

    SharedPgContainer.getInstance().stop();
  }

  @Test
  void sharedPg_startsAndConnects() throws Exception {
    SharedPgContainer container = SharedPgContainer.getInstance();
    container.start();

    assertThat(container.getEndpoint()).startsWith("jdbc:postgresql://");

    DataSource dataSource = container.getDataSource();
    assertThat(dataSource).isNotNull();

    try (Connection conn = dataSource.getConnection();
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery("SELECT 1")) {
      assertThat(rs.next()).isTrue();
      assertThat(rs.getInt(1)).isEqualTo(1);
    }
  }

  @Test
  void start_isIdempotent_reusesRunningContainer() throws Exception {
    SharedPgContainer container = SharedPgContainer.getInstance();
    container.start();
    String endpointAfterFirstStart = container.getEndpoint();
    DataSource dataSourceAfterFirstStart = container.getDataSource();

    container.start();
    String endpointAfterSecondStart = container.getEndpoint();

    assertThat(endpointAfterFirstStart).isEqualTo(endpointAfterSecondStart);
    assertThat(container.getDataSource()).isSameAs(dataSourceAfterFirstStart);
  }
}
