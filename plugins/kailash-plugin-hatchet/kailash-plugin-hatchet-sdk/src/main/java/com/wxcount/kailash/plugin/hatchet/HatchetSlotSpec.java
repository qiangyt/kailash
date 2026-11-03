/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;

@JsonTypeName("hatchet")
public final class HatchetSlotSpec extends SlotSpec {

  @Override
  public String category() {
    return "hatchet";
  }

  @Override
  public String resourceName(String slotId) {
    return "kailash-slot-" + slotId;
  }
}
