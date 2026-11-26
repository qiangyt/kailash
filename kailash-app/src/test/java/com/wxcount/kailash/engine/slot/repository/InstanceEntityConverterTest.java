/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InstanceEntityConverterTest {

  @BeforeAll
  static void installMapper() {
    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @Test
  void attributes_nullRoundTrip_andJsonRoundTrip() {
    InstanceEntity.AttributesConverter converter = new InstanceEntity.AttributesConverter();
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
    Map<String, String> attributes = Map.of("metaPgJdbcUrl", "jdbc:postgresql://h:5432/x");
    assertThat(converter.convertToEntityAttribute(converter.convertToDatabaseColumn(attributes)))
        .isEqualTo(attributes);
  }

  @Test
  void attributes_corruptJsonFailsFast() {
    assertThatThrownBy(
            () -> new InstanceEntity.AttributesConverter().convertToEntityAttribute("{oops"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("corrupt attributes json");
  }

  @Test
  void supportedVersions_nullRoundTrip_andJsonRoundTrip() {
    InstanceEntity.SupportedVersionsConverter converter =
        new InstanceEntity.SupportedVersionsConverter();
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
    assertThat(
            converter.convertToEntityAttribute(
                converter.convertToDatabaseColumn(List.of("8.*", "9.*"))))
        .containsExactly("8.*", "9.*");
  }

  @Test
  void supportedVersions_corruptJsonFailsFast() {
    assertThatThrownBy(
            () -> new InstanceEntity.SupportedVersionsConverter().convertToEntityAttribute("[oops"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("corrupt supported_versions json");
  }
}
