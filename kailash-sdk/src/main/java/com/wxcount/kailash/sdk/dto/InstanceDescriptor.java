/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * sanitized description of a registered instance (safe for consumers — no credentials); appears in
 * the {@code GET /api/categories/{cat}/instances} list and in {@link Slot#instance()}.
 *
 * <p>Value timing of the two fields {@code healthy}/{@code activeSlots}: the instances list
 * endpoint assembles them <b>live</b> at request time (probe + count); {@link Slot#instance()} is
 * assembled on the fly at the engine egress, where the two fields are fixed placeholders (healthy
 * always true, activeSlots always 0 — see the {@code instance} component note on {@link Slot}), and
 * the five registration fields take the registration info at assembly time.
 *
 * @param name instance name (unique at registration time, unique within the category)
 * @param category resource category
 * @param version instance version (declared at registration; null = not declared)
 * @param endpoint access endpoint (per-category form: PG JDBC URL / ES http URL / redis URL etc.)
 * @param managementUrl management-plane address (non-null only for dual-endpoint resources such as
 *     hatchet)
 * @param healthy health status (TCP/protocol probe; live value on the list endpoint, fixed
 *     placeholder true at the slot egress — see the class javadoc)
 * @param activeSlots number of slots currently active on this instance (live value on the list
 *     endpoint, fixed placeholder 0 at the slot egress — see the class javadoc)
 * @param capacity hard per-instance capacity cap (declared by the agent-side inventory; the engine
 *     validates {@code capacity ≥ 1} — the driver.maxCapacity() ceiling check retired with the
 *     agent-only topology)
 * @param agentId username of the owning agent account of the instance (common key for instance
 *     ownership / command isolation / heartbeat; read-only — instance rows are agent-owned since
 *     the agent-only topology, V016)
 * @param tenantId tenant owning the instance (read-only; instances follow the registering agent
 *     account, PROVIDER/platform agents are {@code null}; multitenant and placement design
 *     kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §3/§4)
 * @param site the site the instance resides in (read-only; inherited from the registering agent's
 *     site tag, one half of the isolation key {@code (tenantId, site)}; {@code null} for
 *     PROVIDER/platform-agent instances)
 * @author kailash-sdk
 * @since 1.0
 */
public record InstanceDescriptor(
    @JsonProperty("name") String name,
    @JsonProperty("category") String category,
    @JsonProperty("version") String version,
    @JsonProperty("endpoint") String endpoint,
    @JsonProperty("managementUrl") String managementUrl,
    @JsonProperty("healthy") boolean healthy,
    @JsonProperty("activeSlots") long activeSlots,
    @JsonProperty("capacity") int capacity,
    @JsonProperty("agentId") String agentId,
    @JsonProperty("tenantId") String tenantId,
    @JsonProperty("site") String site) {

  /**
   * nine-parameter convenience construction (the tenant/site ownership fields default to null) —
   * compatibility entry for existing call forms; control-plane assembly (instances list / slot
   * egress) uses the eleven-parameter canonical form with in-row values, and the data-plane driver
   * view ({@link InstanceHandle#toDescriptor}) always uses this form — the handle carries no
   * tenant/site info.
   *
   * @param name instance name
   * @param category resource category
   * @param version instance version
   * @param endpoint access endpoint
   * @param managementUrl management-plane address
   * @param healthy health status
   * @param activeSlots active slot count
   * @param capacity capacity cap
   * @param agentId owning agent account of the instance
   */

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public InstanceDescriptor(
      String name,
      String category,
      String version,
      String endpoint,
      String managementUrl,
      boolean healthy,
      long activeSlots,
      int capacity,
      String agentId) {
    this(
        name,
        category,
        version,
        endpoint,
        managementUrl,
        healthy,
        activeSlots,
        capacity,
        agentId,
        null,
        null);
  }
}
