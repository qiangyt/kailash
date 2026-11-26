/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotSpecJsonConverterTest {

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
  }

  @Test
  void specRoundTripPreservesSubtypeAndFields() {
    SlotSpecJsonConverter converter = new SlotSpecJsonConverter();
    EngineTestSlotSpec spec = new EngineTestSlotSpec("tenant_x", null);
    spec.setTimeoutSeconds(300);
    String json = converter.convertToDatabaseColumn(spec);
    assertThat(json).contains("\"category\":\"engine-test\"");
    SlotSpec back = converter.convertToEntityAttribute(json);
    assertThat(back).isInstanceOf(EngineTestSlotSpec.class);
    assertThat(((EngineTestSlotSpec) back).resourceName("ignored")).isEqualTo("tenant_x");
    assertThat(back.timeoutSeconds()).isEqualTo(300);
  }

  @Test
  void nullSpecAndNullJsonBothMapToNull() {
    SlotSpecJsonConverter converter = new SlotSpecJsonConverter();
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
  }

  @Test
  void corruptJsonFailsFastInsteadOfReturningNull() {
    SlotSpecJsonConverter converter = new SlotSpecJsonConverter();
    assertThatThrownBy(
            () -> converter.convertToEntityAttribute("{\"category\":\"never-registered\"}"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("corrupt spec json");
  }
}
