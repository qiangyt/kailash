/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

public class RedisPinnedSpecModule implements SpecModule {

  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RedisPinnedSlotSpec.class;
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return RedisPinnedSeedSpec.class;
  }

  @Override
  public int resourceSlotCount() {
    return 16;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    RedisPinnedSlotSpec pinned = (RedisPinnedSlotSpec) spec;
    return new ShellSpec(
        null,
        pinned.precreateResource(),
        pinned.requestedCredentials(),
        pinned.version(),
        null,
        null);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return toSeedPayload(((RedisPinnedSlotSpec) spec).seed());
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    return toSeedPayload((RedisPinnedSeedSpec) requestSeed);
  }

  private static SeedPayload toSeedPayload(RedisPinnedSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RedisPinnedSeedPayload(seed.entries());
  }

  @Override
  public String description() {
    return "A Redis logical database (db index 0-15) reached through the Camellia proxy - the route"
        + " pins the db, channels are isolated per slot (1|<slotId>| prefix), EVAL is restricted to"
        + " registered Lua rules. Use for Redisson-style lock/queue tests that must run behind a"
        + " proxy without cross-slot interference.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "redis-pinned", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: endpoint = the proxy address (host:port), resourceName = the pinned db index number, credentials = slot-<slotId> + password (strict two-arg AUTH).
        Usage: connect to endpoint with the returned username+password (never SELECT - the route pins the db; the proxy answers SELECT locally).
        Notes: channelPrefix = null (channels are prefixed 1|<slotId>| by the proxy); EVAL/EVALSHA only runs registered Lua rules (Redisson families are pre-registered); PUBSUB management queries are disabled; no resource entity - any non-null precreateResource value -> 400; credential groups not supported (non-null requestedCredentials -> 400).""";
  }
}
