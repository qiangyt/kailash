/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

/**
 * slot list view (an item of the {@code GET /api/slots} response —
 * kailash/docs/superpowers/specs/2026-09-02-kailash-simple-ui-design.md §2).
 *
 * <p>A list/batch view that omits the {@code instance} field; otherwise it is the full {@link Slot}
 * field set, plus the owner pair of identifiers + creation time + the caller pair — "Slot itself
 * untouched": Slot is the existing contract of endpoints such as acquire (being consumed by tangka
 * IT / qc e2e / kailash-client-java), so the list-specific view is a separate DTO and the contracts
 * of all other endpoints stay unchanged.
 *
 * <p>instance is deliberately not assembled: per-row list assembly would require a per-row lookup
 * in the instance registry, which is expensive; instance is assembled on the fly only at the
 * single-slot query exit — app-side {@code SlotService.toSlot} looks up {@code ka_instance} on the
 * fly by {@code instanceName} and stitches it in, while list assembly (app-side {@code
 * SlotQueryService.toView}) is pure field mapping and does no assembly.
 *
 * @param slotId slot unique identifier
 * @param category resource category
 * @param resourceName infrastructure instance identifier (redis-family three-category distinction:
 *     redis/redis-pinned are dbIndex strings, redis-ns is the slotId itself — same policy as {@link
 *     Slot#resourceName})
 * @param endpoint access endpoint
 * @param credentials connection credentials (redis is never null — per-slot ACL user {@code
 *     slot-<slotId>}, consumers connect with both username and password; the historical shape of
 *     "passwordless instances returning null" is gone with the deployment ACL hardening, same
 *     policy as {@link Slot#credentials})
 * @param status current status
 * @param managementUrl hatchet management-plane address (non-null only for hatchet)
 * @param channelPrefix channel prefix — the pub/sub channel prefix of redis-type slots (the exposed
 *     surface of the persisted {@code ka_slot.channel_prefix} column; non-null only for the
 *     direct-connection redis category, always null otherwise — redis-pinned/redis-ns channels are
 *     rewritten by the proxy and thus always null) — the read path by which consumers rebuild
 *     pub/sub connection parameters from the list after a kailash restart
 * @param expiresAt slot deadline
 * @param tenantId the tenant the slot belongs to (read-only; {@code null} = a ROOT platform-level
 *     acquire or a legacy row from before V014 — same policy as {@link Slot#tenantId}, multitenancy
 *     and placement design
 *     kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §4)
 * @param site the site the slot was placed on (read-only; {@code null} = PROVIDER pool delivery /
 *     no site dimension / unplaced legacy rows — same policy as {@link Slot#site})
 * @param provider whether delivered from the PROVIDER shared pool (read-only; {@code true} = the
 *     consumer can tell it is using fallback resources — same policy as {@link Slot#provider},
 *     design §7; boxed {@link Boolean} for the same reason as there — a missing field in an old
 *     payload deserializes to {@code null} without blowing up, and server-side assembly always sets
 *     a real value)
 * @param ownerUsername owner username (null for legacy slots without an owner; the UI renders "-")
 * @param ownerNickName owner nickname (for the owner column display; null when the owner is null)
 * @param callerApp caller application (an audit side field — who acquired this slot)
 * @param callerRun caller run identifier (an audit side field — which run acquired it)
 * @param createdAt creation time (acquire acceptance time)
 * @author kailash-sdk
 * @since 1.0
 */
public record SlotView(
    String slotId,
    String category,
    String resourceName,
    String endpoint,
    SlotCredentials credentials,
    SlotStatus status,
    String managementUrl,
    String channelPrefix,
    Instant expiresAt,
    String tenantId,
    String site,
    Boolean provider,
    String ownerUsername,
    String ownerNickName,
    String callerApp,
    String callerRun,
    Instant createdAt) {

  /**
   * Fourteen-argument convenience constructor (tenant trio defaulted: tenantId/site = null,
   * provider = false) — a compatibility entry for existing call shapes; list assembly goes through
   * the seventeen-argument canonical constructor with in-row truth values.
   *
   * @param slotId slot unique identifier
   * @param category resource category
   * @param resourceName infrastructure instance identifier
   * @param endpoint access endpoint
   * @param credentials connection credentials
   * @param status current status
   * @param managementUrl hatchet management-plane address (non-null only for hatchet)
   * @param channelPrefix channel prefix (non-null only for redis-type)
   * @param expiresAt slot deadline
   * @param ownerUsername owner username (may be null)
   * @param ownerNickName owner nickname (may be null)
   * @param callerApp caller application (may be null)
   * @param callerRun caller run identifier (may be null)
   * @param createdAt creation time
   */

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SlotView(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      String channelPrefix,
      Instant expiresAt,
      String ownerUsername,
      String ownerNickName,
      String callerApp,
      String callerRun,
      Instant createdAt) {
    this(
        slotId,
        category,
        resourceName,
        endpoint,
        credentials,
        status,
        managementUrl,
        channelPrefix,
        expiresAt,
        null,
        null,
        false,
        ownerUsername,
        ownerNickName,
        callerApp,
        callerRun,
        createdAt);
  }

  /**
   * Thirteen-argument convenience constructor (channelPrefix = null + tenant trio defaulted) — a
   * compatibility entry for existing call shapes; list assembly that needs to expose the channel
   * prefix uses the fourteen-argument shape, production assembly the seventeen-argument canonical.
   *
   * @param slotId slot unique identifier
   * @param category resource category
   * @param resourceName infrastructure instance identifier
   * @param endpoint access endpoint
   * @param credentials connection credentials
   * @param status current status
   * @param managementUrl hatchet management-plane address (non-null only for hatchet)
   * @param expiresAt slot deadline
   * @param ownerUsername owner username (may be null)
   * @param ownerNickName owner nickname (may be null)
   * @param callerApp caller application (may be null)
   * @param callerRun caller run identifier (may be null)
   * @param createdAt creation time
   */

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SlotView(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      Instant expiresAt,
      String ownerUsername,
      String ownerNickName,
      String callerApp,
      String callerRun,
      Instant createdAt) {
    this(
        slotId,
        category,
        resourceName,
        endpoint,
        credentials,
        status,
        managementUrl,
        null,
        expiresAt,
        ownerUsername,
        ownerNickName,
        callerApp,
        callerRun,
        createdAt);
  }
}
