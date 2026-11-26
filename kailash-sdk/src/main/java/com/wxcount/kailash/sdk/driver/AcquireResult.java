/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.SlotCredentials;

/**
 * Acquire write-back result (a one-way return value from driver → engine, introduced when the
 * immutable Slot record replaced SlotEntity: drivers no longer mutate their input; instead they
 * explicitly return the fields they have the final say over).
 *
 * <p>Ownership split: the driver owns credentials, the final resourceName, and both endpoint
 * addresses — endpoint/managementUrl are written back by the driver per this record; at assembly
 * time the engine prefers the write-back values and falls back to the registered instance info
 * bound by placement (the SPI has no endpoint()/managementUrl() methods; drivers do not provide
 * endpoints through the interface); the slot's remaining fields (status etc.) are owned by the
 * engine. If the driver throws, the engine writes back no fields (the service-side resourceName
 * placeholder is kept for release cleanup — semantically identical, word for word, to the old
 * mutable-entity era).
 *
 * <p>Both endpoint fields are nullable: instance-pool drivers (es/redis/minio/mysql/hatchet) all
 * use the two-argument constructor (both endpoints null) — the engine falls back to the
 * endpoint/managementUrl of the bound registered instance, with zero duplication of registration
 * info; pg is the instance-pool exception: it writes back a per-slot endpoint derived from the
 * instance URL (the four-argument constructor, with the libpq {@code options} search_path injection
 * — see {@code PostgresSlotDriver#slotEndpointUrl}), while its managementUrl stays null and still
 * falls back to the instance; instanceless drivers (demo) have no bound instance and must supply
 * the endpoint themselves (e.g. {@code demo://in-memory}).
 *
 * @param credentials access credentials (nullable — e.g. a redis instance without a password
 *     returns null, and the consumer reads null as "no authentication needed"; same semantics as
 *     the old setCredentials(null))
 * @param resourceName final resource name (non-null; when the driver does not rename, the input
 *     {@code slot.resourceName()} is returned as-is — i.e. the engine's placeholder name takes
 *     effect; it differs only when redis writes back the dbIndex, redis-pinned writes back the
 *     dbIndex (chosen by the engine placement layer before being passed in, usually returned
 *     as-is), redis-ns writes back the slotId itself, or hatchet writes back the tenant UUID — for
 *     the redis-family three-category distinction see {@link
 *     com.wxcount.kailash.sdk.dto.Slot#resourceName})
 * @param endpoint access endpoint (the driver write-back value wins; instanceless drivers must
 *     supply it, instance-pool drivers typically pass null and let the engine fall back to the
 *     bound instance — pg is the exception, writing back a per-slot URL derived from the instance
 *     URL with the search_path options injection)
 * @param managementUrl management-plane REST address (present only for dual-endpoint resources such
 *     as hatchet; instance-pool drivers pass null and let the engine fall back)
 * @param channelPrefix channel prefix — the pub/sub channel prefix for redis-like slots: the driver
 *     derives it randomly at acquire (e.g. {@code kg_ab12cd34}), delivers it together with the ACL
 *     channel pattern from the same source, and the engine persists it into {@code
 *     ka_slot.channel_prefix} so consumers can rebuild connection parameters from GET slot. Null
 *     semantics: non-null only for the direct-connection redis category; all other categories are
 *     always {@code null} — redis-pinned / redis-ns are also always null: their channels are
 *     rewritten by the proxy to {@code 1|<slotId>|<original name>}, so the driver derives nothing
 *     and consumers concatenate nothing (no instance-level fallback — unlike the two endpoints,
 *     this field does not accept the bound instance info as fallback)
 * @author kailash-sdk
 * @since 1.0
 */
public record AcquireResult(
    SlotCredentials credentials,
    String resourceName,
    String endpoint,
    String managementUrl,
    String channelPrefix) {

  /**
   * Two-argument constructor (endpoint/managementUrl/channelPrefix = null) — the standard form of
   * instance-pool drivers (es/redis/minio/mysql/hatchet; pg instead writes back a per-slot endpoint
   * via the four-argument constructor, see the class javadoc): the engine falls back to the
   * registration values of the placement-bound registered instance for both endpoints.
   *
   * @param credentials access credentials
   * @param resourceName final resource name
   */
  public AcquireResult(SlotCredentials credentials, String resourceName) {
    this(credentials, resourceName, null, null, null);
  }

  /**
   * Four-argument constructor (channelPrefix = null) — the pre-existing entry point for
   * instanceless drivers such as demo (which supply both endpoints themselves), self-supplied
   * endpoint forms such as chrome, and instance-pool pg writing back a per-slot endpoint derived
   * from the instance URL (its managementUrl is null — instance fallback); channelPrefix is always
   * {@code null} (redis-like drivers that need to write back a channel prefix use the five-argument
   * canonical constructor).
   *
   * @param credentials access credentials
   * @param resourceName final resource name
   * @param endpoint access endpoint
   * @param managementUrl management-plane REST address
   */
  public AcquireResult(
      SlotCredentials credentials, String resourceName, String endpoint, String managementUrl) {
    this(credentials, resourceName, endpoint, managementUrl, null);
  }
}
