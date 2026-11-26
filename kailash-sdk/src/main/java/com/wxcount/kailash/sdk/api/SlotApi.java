/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;

/**
 * Slot lifecycle write-operation contract (acquire / release / provision / snapshot).
 *
 * <p>Split by REST resource: this interface aggregates all write-operation endpoints of the slot
 * resource (POST/DELETE). For read-only observation see {@link ProbeApi}; for restore of the
 * snapshot resource see {@link SnapshotApi}.
 *
 * <p><b>Three-party implementation contract</b>:
 *
 * <ul>
 *   <li><b>Server Facade</b>: Slot Facade implements {@code SlotApi} (in-process, transaction
 *       boundary + orchestration)
 *   <li><b>Server Controller</b>: Slot Controller implements {@code SlotApi} (REST entry point)
 *   <li><b>Generated Client</b>: OpenAPI generated (Java/Python/TS), calls the remote REST endpoint
 * </ul>
 *
 * <p><b>Design constraints</b>:
 *
 * <ul>
 *   <li>No Spring types, no entity dependencies — exposes DTOs only
 *   <li>Exceptions are propagated via {@code com.wxcount.common.exception.BaseException} subclasses
 *   <li>The {@code deprovision} endpoint has been removed — its "delete the resource" semantics are
 *       covered by {@link #release} ({@code forceDrop=true})
 * </ul>
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface SlotApi {

  /**
   * acquire: allocates a slot.
   *
   * <p>Passing a spec with an empty seed means acquire-only, without provisioning (returns an
   * ALLOCATED slot; the caller later provisions explicitly via {@link #provision}); passing a spec
   * with a non-empty seed performs acquire + provision in one step, reaching PROVISIONED. The spec
   * is required.
   *
   * <p>The category is carried by the single source {@code request.spec().category()} (an intrinsic
   * discriminator field of the spec) — the REST path no longer carries {@code {category}} ({@code
   * POST /api/slots}), eliminating path/body dual-source mismatches.
   *
   * <p><b>Admission policy (capacity control
   * kailash/docs/superpowers/specs/2026-09-04-kailash-capacity-stateless-design.md §3.3)</b>:
   * {@code request.whenFull()} decides the behavior when capacity is full — {@code FAIL_FAST}
   * (default) admits in a single shot and fails with 503 {@code NO_CAPACITY} as soon as capacity is
   * full; {@code WAIT} has the server poll and retry outside the transaction until {@code
   * kailash.slot.wait-timeout} (default 10min), and the timeout likewise yields 503 (the message
   * includes the wait duration). Implementations carry this in two methods: {@code acquire} (the
   * single all-in-one transaction core) + {@code acquireWithWait} (the admission orchestration
   * entry, dispatching on whenFull) — the REST entry point always goes through the latter.
   *
   * @param request acquire request (contains the required spec; category comes from {@code
   *     spec.category()}; whenFull defaults to FAIL_FAST)
   * @return the allocated slot (slotId / endpoint / status)
   */
  Slot acquire(AcquireRequest request);

  /**
   * release: releases a slot (physically deletes the slot).
   *
   * <p>{@code forceDrop} controls whether the underlying driver is asked to delete the resource
   * (default true):
   *
   * <ul>
   *   <li>{@code true} (default): driver.deprovision deletes the resource + slotStore.remove
   *       (physically deletes the slot)
   *   <li>{@code false}: slotStore.remove only (physically deletes the slot; the resource is kept
   *       for the client to manage/inspect/debug)
   *   <li><b>redis-pinned / redis-ns exception</b> (final review Important-16): the data of these
   *       two categories is carried by Camellia proxy routing, where {@code forceDrop=false} would
   *       only delete the slot row without tearing down the route/ACL/prefix domain, leaving data
   *       no slot row can own (orphan data) — for them {@code forceDrop=false} always yields 400
   *       {@code kailash.slot.force_drop_required} (the rejection happens before any cleanup
   *       action, with zero row-state change); {@code forceDrop=true} is required for full cleanup
   * </ul>
   *
   * <p>Precondition: the slot must exist (ALLOCATED/PROVISIONED/FAILED can all be released); a
   * missing slot → {@code SLOT_NOT_FOUND}.
   *
   * @param slotId unique identifier of the slot to release
   * @param forceDrop true asks the underlying driver to clean up the resource; false only removes
   *     the slot metadata and keeps the resource (rejected for redis-pinned / redis-ns — see the
   *     exception above, 400)
   */
  void release(String slotId, boolean forceDrop);

  /**
   * provision: provisions an ALLOCATED slot to a usable state (executes the seed subset — performs
   * each category's custom initialization on the resource shell already created during acquire,
   * e.g. loading seedDocs into ES followed by refresh, running seedSql on PG; an empty seed is a
   * no-op).
   *
   * <p>Precondition: the slot must be ALLOCATED (calling again on PROVISIONED → {@code
   * SLOT_STATE_CONFLICT}; 0/1 invocations are guaranteed by the state machine). The body {@link
   * ProvisionRequest} only accepts the seed subset (the shell is already built; provision must not
   * touch shell-building fields). The body is nullable (an empty seed = no-op success, and the slot
   * still counts as provisioned).
   *
   * @param slotId unique identifier of the slot to provision
   * @param body provision request body
   *     (kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
   *     §3.2, contains SeedSpec)
   */
  void provision(String slotId, ProvisionRequest body);

  /**
   * snapshot: takes a snapshot of a slot (for later {@link SnapshotApi#restore} that skips
   * provision).
   *
   * <p>The body is nullable (not passed = default {@code autoDeleteOnRelease=true} — a baseline
   * snapshot is cascade-deleted when the slot is released; for a template snapshot pass {@code
   * false} explicitly, design D1' of 2026-10-20).
   *
   * @param slotId unique identifier of the slot to snapshot
   * @param body snapshot request (nullable — defaults to cascade-delete on release)
   * @return the snapshot (snapshotId / slotId / createdAt / autoDeleteOnRelease)
   */
  Snapshot snapshot(String slotId, SnapshotCreateRequest body);
}
