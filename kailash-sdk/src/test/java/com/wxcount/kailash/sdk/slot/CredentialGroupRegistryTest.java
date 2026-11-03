/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry.GroupMembership;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialGroupRegistryTest {

  private final CredentialGroupRegistry registry =
      new CredentialGroupRegistry("test-cat", "inst-1", new InMemoryCredentialGroupStore());

  @Test
  @DisplayName("requested=null: call newGroupCredentials to derive a new group")
  void join_nullRequests_newGroup() {
    AtomicInteger calls = new AtomicInteger();
    GroupMembership m =
        registry.joinGroup(
            null,
            () -> {
              calls.incrementAndGet();
              return new SlotCredentials("ku_abcd1234", "sk1", null);
            });
    assertThat(m.newGroup()).isTrue();
    assertThat(m.username()).isEqualTo("ku_abcd1234");
    assertThat(calls.get()).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "reuse group for same username: matching password -> reuse; mismatch -> BadRequestException")
  void join_sameUsername_passwordCheck() {
    registry.joinGroup(
        new SlotCredentials("ku_1", "pw1", null), () -> new SlotCredentials("ku_1", "pw1", null));

    GroupMembership m =
        registry.joinGroup(
            new SlotCredentials("ku_1", "pw1", null),
            () -> {
              throw new IllegalStateException("generator should not be called");
            });
    assertThat(m.newGroup()).isFalse();

    assertThatThrownBy(
            () -> registry.joinGroup(new SlotCredentials("ku_1", "other", null), () -> null))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName(
      "requested carries username but group does not exist: create group with requested credentials")
  void join_requestedNewGroup() {
    GroupMembership m =
        registry.joinGroup(
            new SlotCredentials("e2e-group", "pw", null),
            () -> new SlotCredentials("gen", "gen", null));
    assertThat(m.newGroup()).isTrue();
    assertThat(m.username()).isEqualTo("e2e-group");
    assertThat(m.password()).isEqualTo("pw");
  }

  @Test
  @DisplayName(
      "leaveGroup: returns true and removes group when count reaches zero; returns false otherwise")
  void leave_counting() {
    registry.joinGroup(null, () -> new SlotCredentials("ku_1", "pw", null));
    registry.confirmJoin("ku_1");
    registry.joinGroup(new SlotCredentials("ku_1", "pw", null), () -> null);
    registry.confirmJoin("ku_1");
    assertThat(registry.leaveGroup("ku_1")).isFalse();
    assertThat(registry.leaveGroup("ku_1")).isTrue();

    GroupMembership m = registry.joinGroup(new SlotCredentials("ku_1", "pw", null), () -> null);
    assertThat(m.newGroup()).isTrue();
  }

  @Test
  @DisplayName("leaveGroup unknown group: SystemException (dirty state not silenced)")
  void leave_unknownGroup_fails() {
    assertThatThrownBy(() -> registry.leaveGroup("nobody")).isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("requested missing username: BadRequestException (aligned with minio guard)")
  void join_incompleteRequest_fails() {
    assertThatThrownBy(() -> registry.joinGroup(new SlotCredentials(null, "pw", null), () -> null))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName("requested missing password: BadRequestException (same guard, other half branch)")
  void join_incompleteRequest_passwordNull_fails() {
    assertThatThrownBy(
            () -> registry.joinGroup(new SlotCredentials("ku_1", null, null), () -> null))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName(
      "abandonGroup: after rollback of a failed new group, re-joining the same name does not report already-exists")
  void abandon_afterNewGroup_allowsRejoin() {
    registry.joinGroup(null, () -> new SlotCredentials("ku_x", "pw", null));
    registry.abandonGroup("ku_x");
    GroupMembership m = registry.joinGroup(new SlotCredentials("ku_x", "pw", null), () -> null);
    assertThat(m.newGroup()).isTrue();
  }

  @Test
  @DisplayName("debugGroups: snapshot of group usernames (create grows it, abandon shrinks it)")
  void debugGroups_snapshot() {
    assertThat(registry.debugGroups()).isEmpty();
    registry.joinGroup(null, () -> new SlotCredentials("ku_a", "pw", null));
    registry.joinGroup(null, () -> new SlotCredentials("ku_b", "pw", null));

    registry.joinGroup(new SlotCredentials("ku_a", "pw", null), () -> null);
    assertThat(registry.debugGroups()).containsExactlyInAnyOrder("ku_a", "ku_b");
    registry.abandonGroup("ku_a");
    assertThat(registry.debugGroups()).containsExactly("ku_b");
  }

  @Test
  @DisplayName(
      "same store shared by two categories: key spaces isolated (same username is a different group)")
  void category_isolation() {
    InMemoryCredentialGroupStore sharedStore = new InMemoryCredentialGroupStore();
    CredentialGroupRegistry catA = new CredentialGroupRegistry("cat-a", "inst-1", sharedStore);
    CredentialGroupRegistry catB = new CredentialGroupRegistry("cat-b", "inst-1", sharedStore);
    catA.joinGroup(new SlotCredentials("ku_shared", "pw", null), () -> null);

    GroupMembership m = catB.joinGroup(new SlotCredentials("ku_shared", "pw-b", null), () -> null);
    assertThat(m.newGroup()).isTrue();
    assertThat(m.password()).isEqualTo("pw-b");
    assertThat(catA.debugGroups()).containsExactly("ku_shared");
    assertThat(catB.debugGroups()).containsExactly("ku_shared");
  }

  @Test
  @DisplayName(
      "instance dimension: same username on two instances are distinct groups; findInstanceNames"
          + " reports both (per-instance multi-registry key space)")
  void instance_isolation_and_findInstanceNames() {
    InMemoryCredentialGroupStore sharedStore = new InMemoryCredentialGroupStore();
    CredentialGroupRegistry instA = new CredentialGroupRegistry("cat-i", "inst-a", sharedStore);
    CredentialGroupRegistry instB = new CredentialGroupRegistry("cat-i", "inst-b", sharedStore);
    instA.joinGroup(new SlotCredentials("ku_x", "pw-a", null), () -> null);

    GroupMembership m = instB.joinGroup(new SlotCredentials("ku_x", "pw-b", null), () -> null);
    assertThat(m.newGroup()).isTrue();
    assertThat(m.password()).isEqualTo("pw-b");
    assertThat(instA.debugGroups()).containsExactly("ku_x");
    assertThat(instB.debugGroups()).containsExactly("ku_x");

    assertThat(sharedStore.findInstanceNames("cat-i", "ku_x"))
        .containsExactlyInAnyOrder("inst-a", "inst-b");
    assertThat(sharedStore.findInstanceNames("cat-i", "ku-none")).isEmpty();
    assertThat(sharedStore.findInstanceNames("cat-none", "ku_x")).isEmpty();
  }
}
