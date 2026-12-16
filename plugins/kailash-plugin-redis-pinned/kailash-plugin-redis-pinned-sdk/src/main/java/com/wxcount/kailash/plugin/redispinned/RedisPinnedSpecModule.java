/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

public class RedisPinnedSpecModule implements SpecModule {

  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RedisPinnedSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return RedisPinnedConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((RedisPinnedConnection) connection).deriveUrls(credentials);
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
        Returns: connection = structured fields (scheme=redis, host/port = the proxy address, db = the pinned db index, view-only), urls = redis (no credentials, deliberately no /db segment - the route pins the db) and redisAuth (credentials in the URL userinfo); resourceName = the pinned db index number, credentials = slot-<slotId> + password (strict two-arg AUTH).
        Usage: connect with the redis/redisAuth url (never SELECT - the route pins the db; the proxy answers SELECT locally; a client-side db setting is inert).
        Notes: EVAL/EVALSHA only runs registered Lua rules (Redisson families are pre-registered); PUBSUB management queries are disabled; no resource entity - any non-null precreateResource value -> 400; credential groups not supported (non-null requestedCredentials -> 400).""";
  }
}
