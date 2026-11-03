/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.api.ProbeApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class ProbeFacade implements ProbeApi {

  private final SlotService slotService;

  public ProbeFacade(SlotService slotService) {
    this.slotService = slotService;
  }

  @Override
  public ProbeResult.HealthProbe health(String slotId) {
    SlotEntity slot = slotService.findSlotOrThrow(slotId);
    Authz.checkSlotOwner(slot, AuthContext.get());
    return slotService.probeHealth(slot);
  }

  @Override
  public ProbeResult.LogsProbe logs(String slotId, int page, int size, String query) {
    SlotEntity slot = slotService.findSlotOrThrow(slotId);
    Authz.checkSlotOwner(slot, AuthContext.get());
    return slotService.probeLogs(slot, page, size, query);
  }

  @Override
  public ProbeResult.StatsProbe stats(String slotId) {
    SlotEntity slot = slotService.findSlotOrThrow(slotId);
    Authz.checkSlotOwner(slot, AuthContext.get());
    return slotService.probeStats(slot);
  }
}
