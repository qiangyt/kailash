/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

/** Hatchet plugin DTO registration (no seed - seedSpecType() uses the interface default null). */
public class HatchetSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return HatchetSlotSpec.class;
  }

  @Override
  public String description() {
    return "A Hatchet workflow-engine tenant. Use when you need an isolated hatchet tenant (with a "
        + "gRPC/API token) to run workflow tests - one slot = a dedicated tenant + token on a shared "
        + "hatchet instance.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "hatchet", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: endpoint = the hatchet gRPC address, credentials.token = the tenant token, resourceName = the tenant UUID.
        Usage: connect a hatchet SDK to endpoint with the token to register workers / trigger workflows.
        Notes: the spec has no own fields and no seed (workflow definitions are registered by client workers, not via seed); precreateResource omitted/true creates the tenant (explicit false -> 400); credential groups not supported (non-null requestedCredentials -> 400).""";
  }
}
