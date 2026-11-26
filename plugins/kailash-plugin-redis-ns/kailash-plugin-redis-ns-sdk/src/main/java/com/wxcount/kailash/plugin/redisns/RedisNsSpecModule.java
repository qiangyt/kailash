/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

public class RedisNsSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RedisNsSlotSpec.class;
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return RedisNsSeedSpec.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {

    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return toSeedPayload(((RedisNsSlotSpec) spec).seed());
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return toSeedPayload((RedisNsSeedSpec) requestSeed);
  }

  private SeedPayload toSeedPayload(RedisNsSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RedisNsSeedPayload(seed.entries());
  }

  @Override
  public String description() {
    return "A Redis key namespace (physical key/channel prefix 1|<slotId>| enforced by a Camellia"
        + " proxy) for server-enforced isolation on a shared Redis - use when you need key+channel"
        + " isolation without the 16-db limit; EVAL/MULTI-EXEC work, pub/sub admin queries are"
        + " disabled.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "redis-ns", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: endpoint = the proxy address, resourceName = the slotId itself, channelPrefix = null.
        Usage: connect to endpoint with a redis client using username+password (both required), keys and channels are your own logical names - the proxy transparently isolates them per slot.
        Notes: no resource entity and no db concept - any non-null precreateResource value (true/false) -> 400; credential groups not supported (non-null requestedCredentials -> 400); DATABASE/SELECT config is inert (answered locally, never switches db); PUBSUB admin queries (CHANNELS/NUMSUB/SHARDCHANNELS/SHARDNUMSUB/NUMPAT) are denied; scripts (EVAL) can enumerate other slots' key NAMES but never read their values (honest boundary); release requires forceDrop=true.""";
  }
}
