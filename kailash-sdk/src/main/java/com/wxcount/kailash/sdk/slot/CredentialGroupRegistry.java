/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore.GroupCredentials;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Credential group state registry (design 2026-08-28 §3.2; persistence rework 2026-09-01 §4.2;
 * instance pool extension 2026-09-03) — isolates the key space by (category, instanceName) (via the
 * category + instance_name columns after persistence) and manages "username → credentials +
 * in-group slot count".
 *
 * <p>Per-instance instances: one registry instance per (category, instance); the key space includes
 * the instance dimension — the same group name on different instances is a different group;
 * group-affinity placement queries (which instances a group name currently lives on) go through
 * {@link CredentialGroupStore#findInstanceNames(String, String)}.
 *
 * <p>Pure orchestration layer: all group state reads/writes are delegated to {@link
 * CredentialGroupStore} (the in-memory implementation serves driver UTs; engine's JPA
 * implementation serves production wiring); privilege handling (GRANT/role overrides/policy
 * rewriting) and resource cleanup are implemented by each driver around join/leave. All methods are
 * synchronized(this) — same-category group operations are serialized in-process (called within the
 * driver's "scan + claim" serial section); count atomicity is owned by the store.
 */
public final class CredentialGroupRegistry {

  private final String category;
  private final String instanceName;
  private final CredentialGroupStore store;

  /**
   * @param category the category (key-space isolation dimension; maps to the category column after
   *     persistence)
   * @param instanceName the instance name (key-space isolation dimension; maps to the instance_name
   *     column after persistence — per-instance semantics)
   * @param store the group state access implementation (InMemoryCredentialGroupStore for driver
   *     UTs; engine's JPA implementation for production wiring)
   */
  public CredentialGroupRegistry(String category, String instanceName, CredentialGroupStore store) {
    this.category = category;
    this.instanceName = instanceName;
    this.store = store;
  }

  /**
   * Join result: group credentials plus whether the group is newly created (for new groups the
   * caller must actually run CREATE USER/ROLE against the infrastructure).
   */
  public record GroupMembership(String username, String password, boolean newGroup) {}

  /**
   * Joins (or creates) a credential group.
   *
   * @param requested the requested credentials ({@code null} = derive a new group);
   *     username+password must both be present
   * @param newGroupCredentials generator for the derived new-group credentials (invoked only when
   *     requested is {@code null})
   * @return the group credentials plus the newGroup flag
   * @throws BadRequestException same username with a different password, or requested missing
   *     username/password
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public GroupMembership joinGroup(
      SlotCredentials requested, Supplier<SlotCredentials> newGroupCredentials) {
    synchronized (this) {
      if (requested == null) {
        SlotCredentials generated = newGroupCredentials.get();
        store.create(category, instanceName, generated.username(), generated.password());
        return new GroupMembership(generated.username(), generated.password(), true);
      }
      if (requested.username() == null || requested.password() == null) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "requestedCredentials must carry username+password, got: " + requested);
      }
      Optional<GroupCredentials> existing =
          store.find(category, instanceName, requested.username());
      if (existing.isPresent()) {
        if (!existing.get().password().equals(requested.password())) {
          throw new BadRequestException(
              SlotErrorCode.SPEC_FIELD_INVALID,
              "credential group "
                  + requested.username()
                  + " already exists and password does not match (slots in the same group must share the same credentials)");
        }
        return new GroupMembership(existing.get().username(), existing.get().password(), false);
      }
      store.create(category, instanceName, requested.username(), requested.password());
      return new GroupMembership(requested.username(), requested.password(), true);
    }
  }

  /**
   * Leaves the group (decrements the in-group count by one).
   *
   * @param username the group username
   * @return true = the group reached zero and was removed (the caller runs DROP USER/ROLE +
   *     cleanup); false = the group still has slots
   * @throws com.wxcount.common.exception.SystemException the username has no group (dirty state —
   *     must not happen, fail-fast instead of staying silent; thrown by the store)
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public boolean leaveGroup(String username) {
    synchronized (this) {
      return store.decrementAndRemoveIfZero(category, instanceName, username);
    }
  }

  /**
   * Increments the in-group count by one (the driver calls this after all infrastructure operations
   * succeed).
   *
   * @param username the group username
   * @throws com.wxcount.common.exception.SystemException the username has no group (thrown by the
   *     store)
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void confirmJoin(String username) {
    synchronized (this) {
      store.increment(category, instanceName, username);
    }
  }

  /**
   * Abandons the group (only for rolling back a failed new-group creation — removes directly
   * without checking the count).
   *
   * @param username the group username
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void abandonGroup(String username) {
    synchronized (this) {
      store.delete(category, instanceName, username);
    }
  }

  /** Test observation: snapshot of group names. */
  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  Set<String> debugGroups() {
    synchronized (this) {
      return store.list(category, instanceName);
    }
  }
}
