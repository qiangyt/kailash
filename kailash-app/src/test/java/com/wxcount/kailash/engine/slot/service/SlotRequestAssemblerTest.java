/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class SlotRequestAssemblerTest {

  private final SlotRequestAssembler assembler =
      new SlotRequestAssembler(
          new SpecModuleRegistry(List.of()),
          mock(InstanceRepository.class),
          mock(InstanceService.class));

  private static SlotSpec ghostSpec() {
    return new SlotSpec() {
      @Override
      public String category() {
        return "ghost-cat";
      }

      @Override
      public String resourceName(String slotId) {
        return "kg-ghost";
      }
    };
  }

  @Test
  @DisplayName("shellRequestOf: spec category without a SpecModule -> InternalErrorException")
  void shellRequestOfUnknownCategoryFailsFast() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("slot-x");
    slot.setResourceName("kg-abc");
    slot.setSpec(ghostSpec());

    assertThatThrownBy(() -> assembler.shellRequestOf(slot))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no SpecModule registered for category: ghost-cat");
  }
}
