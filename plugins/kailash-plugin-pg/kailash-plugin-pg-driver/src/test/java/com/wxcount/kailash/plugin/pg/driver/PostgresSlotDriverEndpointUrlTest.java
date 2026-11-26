/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresSlotDriverEndpointUrlTest {

  @Test
  void slotEndpointUrl_appendsEncodedSearchPathOptions() {
    assertThat(
            PostgresSlotDriver.slotEndpointUrl(
                "jdbc:postgresql://ut:5432/kailash", "kg_aaaabbbb_it_x"))
        .isEqualTo(
            "jdbc:postgresql://ut:5432/kailash?options=-c%20search_path%3Dkg_aaaabbbb_it_x%2Cpublic");
    assertThat(
            PostgresSlotDriver.slotEndpointUrl(
                "jdbc:postgresql://ut:5432/kailash?sslmode=disable", "kg_aaaabbbb_it_x"))
        .isEqualTo(
            "jdbc:postgresql://ut:5432/kailash?sslmode=disable&options=-c%20search_path%3Dkg_aaaabbbb_it_x%2Cpublic");
  }

  @Test
  void slotEndpointUrl_instanceUrlCarryingOptions_failFast() {
    assertThatThrownBy(
            () ->
                PostgresSlotDriver.slotEndpointUrl(
                    "jdbc:postgresql://ut:5432/kailash?options=-c%20geqo%3Doff",
                    "kg_aaaabbbb_it_x"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options");
  }

  @Test
  void slotEndpointUrl_instanceUrlCarryingBareOptionsKey_failFast() {
    assertThatThrownBy(
            () ->
                PostgresSlotDriver.slotEndpointUrl(
                    "jdbc:postgresql://ut:5432/kailash?options", "kg_aaaabbbb_it_x"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options");
  }
}
