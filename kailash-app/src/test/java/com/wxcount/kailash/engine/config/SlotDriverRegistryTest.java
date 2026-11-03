/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotDriverRegistryTest {

  private static SlotDriver stubDriver(String category) {
    return new MinimalStubSlotDriver(category) {};
  }

  @Test
  @DisplayName("two drivers with the same category -> startup fail-fast (category collision)")
  void duplicateCategoryFailsFast() {
    assertThatThrownBy(() -> new SlotDriverRegistry(List.of(stubDriver("x"), stubDriver("x"))))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("category collision")
        .hasMessageContaining("x");
  }

  @Test
  @DisplayName("unregistered category -> UNKNOWN_CATEGORY")
  void unknownCategoryRejected() {
    SlotDriverRegistry registry = new SlotDriverRegistry(List.of(stubDriver("x")));
    assertThatThrownBy(() -> registry.get("y"))
        .isInstanceOf(BadRequestException.class)
        .satisfies(
            t ->
                assertThat(((BadRequestException) t).getErrorCode())
                    .isEqualTo(SlotErrorCode.UNKNOWN_CATEGORY));
    assertThat(registry.categories()).containsExactly("x");
  }

  @Test
  @DisplayName("get registered driver by category")
  void getReturnsRegisteredDriver() {
    SlotDriver x = stubDriver("x");
    SlotDriver y = stubDriver("y");
    SlotDriverRegistry registry = new SlotDriverRegistry(List.of(x, y));

    assertThat(registry.get("x")).isSameAs(x);
    assertThat(registry.get("y")).isSameAs(y);
    assertThat(registry.categories()).containsExactlyInAnyOrder("x", "y");
  }
}
