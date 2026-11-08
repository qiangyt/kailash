/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

public class ChromeSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return ChromeSlotSpec.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    ShellSpec base = SpecModule.super.toShellSpec(spec);
    return new ShellSpec(
        base.suffix(),
        base.precreateResource(),
        base.requestedCredentials(),
        base.version(),
        base.createSchemaPrivilege(),
        ((ChromeSlotSpec) spec).proxyPort());
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return null;
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    if (requestSeed == null || requestSeed.isEmpty()) {
      return null;
    }
    throw new UnsupportedOperationException(
        "chrome slots do not support seed (ChromeSlotSpec carries no seed field; a browser context"
            + " takes no initialization data)");
  }

  @Override
  public String description() {
    return "A Chrome browser context (CDP). Use when you need an isolated browser context for frontend "
        + "e2e or crawling - one slot = a CDP browser context on a shared chrome instance, accessed "
        + "through the kailash CDP relay.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "chrome", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: credentials = null (CDP has no credential semantics); the deliverable is endpoint = <kailash-base>/api/slots/{slotId}/cdp - connect to CDP through the relay with a Bearer token (Authorization header, or ?token= query as fallback).
        Usage: point a CDP client (e.g. agent-browser/playwright) at the relay address given by endpoint.
        Notes: proxyPort optional - when set, this context reaches the network through the tunnel socks5 proxy; precreateResource/version/requestedCredentials not applicable (any non-null value -> 400; the context is created on acquire); no seed.""";
  }
}
