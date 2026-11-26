/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

/** Redis plugin DTO registration. */
public class RedisSpecModule implements SpecModule {

  /**
   * The number of databases per Redis instance (0-15, a protocol constant) — the single source of
   * the bit-mapped resource domain: both the {@link #resourceSlotCount()} report (consumed by the
   * engine placement side — agent-only C2 Task 6a removed drivers from the engine image, the domain
   * size is read through the sdk report) and the driver-side maxCapacity/pickResourceSlot overrides
   * share this constant.
   */
  public static final int DB_COUNT = 16;

  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RedisSlotSpec.class;
  }

  @Override
  public int resourceSlotCount() {
    return DB_COUNT;
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return RedisSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return RedisSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return RedisSpecTranslator.toShellSpec((RedisSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return RedisSpecTranslator.toSeedPayload((RedisSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return RedisSpecTranslator.toSeedPayload((RedisSeedSpec) requestSeed);
  }

  @Override
  public String description() {
    return "A Redis logical database (db index). Use when you need an isolated Redis db for cache/queue "
        + "tests - one slot = a db index (0-15) on a shared Redis instance, flushed (flushDB) on acquire.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "redis", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: endpoint = the Redis address (host:port), resourceName = the db index number.
        Usage: connect to endpoint with any redis client, SELECT the db number given by resourceName, and use it.
        Notes: no resource entity - any non-null precreateResource value (true/false) -> 400; credential groups not supported (non-null requestedCredentials -> 400); seed can load key/value entries on provision.""";
  }
}
