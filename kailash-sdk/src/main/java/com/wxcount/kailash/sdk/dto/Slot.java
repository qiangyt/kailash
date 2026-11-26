/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

/**
 * slot resource isolation unit (the return value from the consumer's perspective).
 *
 * <p>One slot corresponds to an isolated instance of one category of infrastructure (ES: a
 * dedicated index; PG: a dedicated schema; hatchet: a dedicated tenant). slotId is globally unique
 * and never repeats across categories.
 *
 * @param slotId slot unique identifier
 * @param category resource category ("elasticsearch" / "postgresql" / "hatchet" etc., consistent
 *     with {@link com.wxcount.kailash.sdk.dto.SlotSpec#category()})
 * @param resourceName infrastructure instance identifier (ES: index name / PG: schema name /
 *     hatchet: tenant UUID / redis: the dbIndex as a decimal string such as "3" — parsed on the
 *     consumer side; the contract no longer carries a separate database field; redis-family
 *     three-category distinction (redis-pinned/ns delivery, workspace
 *     docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md §4): redis and redis-pinned are
 *     both dbIndex strings — the former connects directly and picks its own db, the latter is
 *     pinned via the proxy and cannot SELECT; redis-ns is the slotId itself — the physical prefix
 *     {@code 1|<slotId>|} never enters resourceName, and consumers only ever see logical keys)
 * @param endpoint access endpoint (ES: cluster URL; PG: JDBC URL; hatchet: consumer gRPC address) —
 *     assembled by the engine with two-tier priority: the value written back by the driver via
 *     {@code AcquireResult} wins, otherwise the endpoint of the registered instance bound by
 *     placement (instance pool
 *     kailash/docs/superpowers/specs/2026-09-01-kailash-instance-pool-design.md §5.4; the SPI has
 *     no endpoint() method, so drivers do not provide endpoints through the interface)
 * @param credentials connection credentials (ES/PG/redis fill the username+password group, hatchet
 *     fills the token group, see {@link SlotCredentials}; the redis-family three categories
 *     (redis/redis-pinned/redis-ns) are never null — the driver creates a dedicated ACL user per
 *     slot (shaped {@code slot-<slotId>}, not default), and consumers must connect with both
 *     username and password (single-argument AUTH authenticates as default and must fail, and the
 *     redis-pinned/ns proxy rejects single-argument AUTH outright); the historical shape of
 *     "passwordless instances returning null" is gone with the deployment ACL hardening — null
 *     remains only as the theoretical form for unauthenticated resources, and all first-party
 *     categories are non-null)
 * @param status current status (see {@link SlotStatus})
 * @param managementUrl hatchet management-plane REST address (non-null only for the hatchet
 *     category: {@code http://<host>:<restPort>}; the target of the management-plane client —
 *     createTenant/mintToken/self-healing attach). All other categories are always null. The
 *     hatchet {@code endpoint} is the consumer gRPC address (used by workers to connect);
 *     management-plane operations must go through this field — the two ports are independent (the
 *     REST port cannot be derived from the gRPC port). The assembly chain matches {@code endpoint}:
 *     the value written back by the driver via {@code AcquireResult} wins, otherwise the
 *     managementUrl of the bound registered instance.
 * @param channelPrefix channel prefix — the pub/sub channel prefix of redis-type slots (randomly
 *     derived by the driver at acquire and delivered together with the ACL channel pattern; written
 *     back via {@code AcquireResult} and persisted to {@code ka_slot.channel_prefix}). Non-null
 *     only for the direct-connection redis category, always null for the rest — redis-pinned /
 *     redis-ns are also always null (their channels are rewritten by the proxy to {@code
 *     1|<slotId>|<original name>}; consumers concatenate no prefix and have no value to rebuild
 *     from, redis-pinned/ns delivery spec §4); the null semantics mirror {@code managementUrl}
 *     being non-null only for hatchet. Persistence motive: after a kailash restart, consumers can
 *     rebuild pub/sub connection parameters from this field
 * @param expiresAt slot deadline (acquire acceptance time + effective TTL; the timeout reaper
 *     reclaims the slot by it; serialized as an ISO-8601 string)
 * @param tenantId the tenant the slot belongs to (read-only; persisted at acquire as the
 *     requester's tenant — multitenancy and placement design
 *     kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §4; {@code
 *     null} = a ROOT platform-level acquire or a legacy row from before V014)
 * @param site the site the slot was placed on (read-only; a snapshot of the site of the instance
 *     selected by placement; {@code null} = PROVIDER pool delivery / no site dimension (ROOT, no
 *     sitePriority configured, unplaced legacy rows))
 * @param provider whether delivered from the PROVIDER shared pool (read-only; {@code true} = the
 *     consumer can tell it is using fallback resources, design §7. Boxed {@link Boolean} rather
 *     than a primitive — when an old payload lacks this field, deserialization yields {@code null}
 *     instead of blowing up (Jackson 3 fills a missing primitive with null; the default {@code
 *     FAIL_ON_NULL_FOR_PRIMITIVES} would throw outright; server-side assembly always sets a real
 *     value {@code true}/{@code false}, and {@code null} is only a legacy-contract compatibility
 *     shape)
 * @param instance sanitized description of the bound instance (no credentials). Assembled on the
 *     fly at the engine exit (not a persisted snapshot): the five registration fields
 *     (name/category/version/ endpoint/managementUrl) take the instance pool registration
 *     information at assembly time — after re-registration under the same name the exit takes the
 *     latest values; capacity is the in-row value (the capacity declared in the agent-side
 *     inventory, engine-checked {@code ≥ 1}); healthy/activeSlots do not reflect runtime state
 *     (healthy is always true — placement only picks healthy instances; activeSlots is always 0 —
 *     live counts belong to the instances list endpoint). Always null for instanceless categories
 *     such as demo and for unplaced legacy slots — Jackson deserialization yields null when the
 *     field is missing, compatible in both directions with old payloads/old clients
 * @author kailash-sdk
 * @since 1.0
 */
public record Slot(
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
    InstanceDescriptor instance) {

  /**
   * Ten-argument convenience constructor (tenant trio defaulted: tenantId/site = null, provider =
   * false) — a compatibility entry for existing call shapes; production assembly (the engine exit)
   * goes through the thirteen-argument canonical constructor with in-row truth values.
   *
   * @param slotId slot unique identifier
   * @param category resource category
   * @param resourceName infrastructure instance identifier
   * @param endpoint access endpoint
   * @param credentials connection credentials
   * @param status current status
   * @param managementUrl hatchet management-plane REST address (non-null only for hatchet)
   * @param channelPrefix channel prefix (non-null only for redis-type)
   * @param expiresAt slot deadline
   * @param instance sanitized description of the bound instance (may be null)
   */

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public Slot(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      String channelPrefix,
      Instant expiresAt,
      InstanceDescriptor instance) {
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
        instance);
  }

  /**
   * Nine-argument convenience constructor (channelPrefix = null + tenant trio defaulted) — a
   * compatibility entry for existing call shapes; redis-type assembly that needs to write back the
   * channel prefix uses the ten-argument shape, production assembly the thirteen-argument
   * canonical.
   *
   * @param slotId slot unique identifier
   * @param category resource category
   * @param resourceName infrastructure instance identifier
   * @param endpoint access endpoint
   * @param credentials connection credentials
   * @param status current status
   * @param managementUrl hatchet management-plane REST address (non-null only for hatchet)
   * @param expiresAt slot deadline
   * @param instance sanitized description of the bound instance (may be null)
   */
  public Slot(
      String slotId,
      String category,
      String resourceName,
      String endpoint,
      SlotCredentials credentials,
      SlotStatus status,
      String managementUrl,
      Instant expiresAt,
      InstanceDescriptor instance) {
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
        instance);
  }
}
