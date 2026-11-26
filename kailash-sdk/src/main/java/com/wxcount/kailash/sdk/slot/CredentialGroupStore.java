/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.Optional;
import java.util.Set;

/**
 * Credential group state access SPI (persistence rework 2026-09-01 §4.1; instance pool extension
 * 2026-09-03 — the key space gains the instance dimension) — the read/write boundary for
 * "category+instance+username → password + in-group slot count".
 *
 * <p>The sdk defines only the contract (zero JPA dependency): engine provides the JPA
 * implementation (the only legitimate source for production wiring, fail-fast when the bean is
 * missing, no-fallback); {@link InMemoryCredentialGroupStore} exists only for driver UTs to hand in
 * explicitly. Concurrency semantics: same-category group operations are serialized in-process by
 * {@link CredentialGroupRegistry}'s method-level synchronized; count atomicity is owned by the
 * store implementation (the JPA implementation uses atomic SQL UPDATEs).
 *
 * <p>The key space has three dimensions (category, instanceName, username) — the same group name
 * can exist on different instances. Group-affinity placement is <b>strict narrowing</b>, not "best
 * effort": once a group has a bound instance, same-group acquire places only on that instance
 * (group credentials are created only there, so placing elsewhere would leave them invalid; a
 * pinned instance that is full or unhealthy → 503, no switch to another instance). {@link
 * #findInstanceNames} serves placement decisions by looking up which instances a group name
 * currently lives on.
 */
public interface CredentialGroupStore {

  /** Snapshot of the group credentials. */
  record GroupCredentials(String username, String password) {}

  /**
   * Looks up the group credentials.
   *
   * @param category the category (key-space isolation dimension; maps to the category column after
   *     persistence)
   * @param instanceName the instance name (key-space isolation dimension; maps to the instance_name
   *     column after persistence)
   * @param username the group username
   * @return the group credentials snapshot; no group → empty
   */
  Optional<GroupCredentials> find(String category, String instanceName, String username);

  /**
   * Creates a group (the count starts at 0). A unique constraint acts as the backstop for
   * concurrent creation (cannot happen under a single instance + registry synchronized; a conflict
   * is thrown, never swallowed).
   *
   * <p>The conflict exception type depends on the implementation: the JPA implementation throws
   * {@code DataIntegrityViolationException} (classified inside the store by the cause chain on the
   * SQLite side; natively translated by Spring on the MySQL side); the in-memory implementation
   * throws SystemException(ILLEGAL_STATE) for an existing group.
   *
   * @param category the category
   * @param instanceName the instance name
   * @param username the group username
   * @param password the group password
   */
  void create(String category, String instanceName, String username, String password);

  /**
   * Increments the in-group count by one (the driver calls this after all infrastructure operations
   * succeed). Missing group → SystemException(ILLEGAL_STATE) (matching the original confirmJoin
   * semantics: dirty state fails fast instead of staying silent).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param username the group username
   */
  void increment(String category, String instanceName, String username);

  /**
   * Decrements the in-group count by one; when it reaches zero the group is removed and true is
   * returned. Missing group → SystemException(ILLEGAL_STATE) (matching the original leaveGroup
   * semantics: dirty state fails fast instead of staying silent). "Decrement the count + remove the
   * row at zero" completes atomically within a single transaction inside the implementation
   * (decided in kailash/docs/superpowers/specs/2026-09-01-kailash-persistent-repository-design.md
   * D9 — no count=0 residual window).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param username the group username
   * @return true = the group reached zero and was removed (the caller runs DROP USER/ROLE +
   *     cleanup); false = the group still has slots
   */
  boolean decrementAndRemoveIfZero(String category, String instanceName, String username);

  /**
   * Removes the group unconditionally (used by abandonGroup rollback — does not check the count;
   * idempotent, no throw when the group does not exist).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param username the group username
   */
  void delete(String category, String instanceName, String username);

  /**
   * Test observation: snapshot of group names.
   *
   * @param category the category
   * @param instanceName the instance name
   * @return all group usernames under the given (category, instanceName) (none → empty set)
   */
  Set<String> list(String category, String instanceName);

  /**
   * For group-affinity placement: which instances the group name currently exists on (normally 0 or
   * 1 — a cross-instance residue after the group row was removed at zero is a dirty-state signal).
   *
   * @param category the category
   * @param username the group username
   * @return the set of instance names where the group lives (none → empty set)
   */
  Set<String> findInstanceNames(String category, String username);

  /**
   * Persists the group hex (i6, 2026-10-12 security ledger batch 5): the group namespace segment of
   * the es/minio drivers — the hex segment in resource names {@code kg-<group hex>-…} and in
   * privilege object names, randomly derived once at group creation and unchanged while the group
   * lives. It used to live only in the driver's in-process map and was wiped on kailash restart —
   * reusing a group created before the restart then hit a map miss and threw ISE outright
   * (group/user/resource all alive, just not findable). This method persists the hex alongside the
   * credential group row; after a restart the driver falls back to {@link #findGroupHex} on an
   * in-memory miss.
   *
   * <p>Caller contract: called once at group creation (in acquire's new-group branch, after all
   * instance DDL succeeds and the count is confirmed); when a group is removed at zero the hex
   * disappears together with the group row (the hex lives on the group row, so the implementation
   * needs no separate cleanup). Repeated calls with the same key are overwrites (last write wins).
   *
   * <p>Default empty implementation: keeps the status quo for third-party stores unaware of the hex
   * concept — the driver gets no value from the fallback, and reusing a pre-restart group still
   * takes the existing ISE path; behavior is unchanged by this SPI method addition. Implementations
   * should fail fast when the group does not exist (JPA/in-memory implementations throw {@code
   * SystemException(ILLEGAL_STATE)}, matching {@link #increment}) — the hex is only ever attached
   * to a freshly created group; failing to attach means inconsistent state, never silently
   * swallowed.
   *
   * @param category the category (key-space isolation dimension)
   * @param instanceName the instance name (key-space isolation dimension)
   * @param username the group username
   * @param hex the group hex (8 lowercase hex characters, {@code SlotNameDeriver.HEX_LENGTH})
   */
  default void saveGroupHex(String category, String instanceName, String username, String hex) {

  }

  /**
   * Reads back the group hex persisted by {@link #saveGroupHex} (the fallback channel when the
   * driver's in-memory cache misses, i6).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param username the group username
   * @return the group hex; missing group, or a group created before the hex persistence mechanism
   *     shipped (column NULL) → {@code null} — null is not an error; the driver keeps its existing
   *     ISE + warn behavior based on it
   */
  default String findGroupHex(String category, String instanceName, String username) {
    return null;
  }
}
