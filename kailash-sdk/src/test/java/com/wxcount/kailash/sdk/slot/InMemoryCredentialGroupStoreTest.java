/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.SystemException;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryCredentialGroupStoreTest {

  private final InMemoryCredentialGroupStore store = new InMemoryCredentialGroupStore();

  private static final String INSTANCE = "inst-1";

  @Test
  @DisplayName("find: returns empty for non-existent group")
  void find_nonExistent() {
    assertThat(store.find("cat", INSTANCE, "user")).isEmpty();
  }

  @Test
  @DisplayName("create + find: returns credentials after creation")
  void createAndFind() {
    store.create("cat", INSTANCE, "user1", "pass1");
    Optional<CredentialGroupStore.GroupCredentials> result = store.find("cat", INSTANCE, "user1");
    assertThat(result).isPresent();
    assertThat(result.get().username()).isEqualTo("user1");
    assertThat(result.get().password()).isEqualTo("pass1");
  }

  @Test
  @DisplayName("create: throws SystemException if group already exists")
  void create_duplicate() {
    store.create("cat", INSTANCE, "user1", "pass1");
    assertThatThrownBy(() -> store.create("cat", INSTANCE, "user1", "pass1"))
        .isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("increment: increases count for existing group")
  void increment() {
    store.create("cat", INSTANCE, "user1", "pass1");
    store.increment("cat", INSTANCE, "user1");
    store.increment("cat", INSTANCE, "user1");

    assertThat(store.decrementAndRemoveIfZero("cat", INSTANCE, "user1")).isFalse();
    assertThat(store.decrementAndRemoveIfZero("cat", INSTANCE, "user1"))
        .isTrue();
  }

  @Test
  @DisplayName("increment: throws SystemException for non-existent group")
  void increment_nonExistent() {
    assertThatThrownBy(() -> store.increment("cat", INSTANCE, "nobody"))
        .isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("decrementAndRemoveIfZero: removes group when count reaches zero")
  void decrementAndRemoveIfZero_removesWhenZero() {
    store.create("cat", INSTANCE, "user1", "pass1");
    store.increment("cat", INSTANCE, "user1");
    assertThat(store.decrementAndRemoveIfZero("cat", INSTANCE, "user1")).isTrue();
    assertThat(store.find("cat", INSTANCE, "user1")).isEmpty();
  }

  @Test
  @DisplayName("decrementAndRemoveIfZero: returns false when count still > 0")
  void decrementAndRemoveIfZero_notRemovedWhenNonZero() {
    store.create("cat", INSTANCE, "user1", "pass1");
    store.increment("cat", INSTANCE, "user1");
    store.increment("cat", INSTANCE, "user1");
    assertThat(store.decrementAndRemoveIfZero("cat", INSTANCE, "user1")).isFalse();
    assertThat(store.find("cat", INSTANCE, "user1")).isPresent();
  }

  @Test
  @DisplayName("decrementAndRemoveIfZero: throws SystemException for non-existent group")
  void decrementAndRemoveIfZero_nonExistent() {
    assertThatThrownBy(() -> store.decrementAndRemoveIfZero("cat", INSTANCE, "nobody"))
        .isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("delete: removes group regardless of count")
  void delete() {
    store.create("cat", INSTANCE, "user1", "pass1");
    store.increment("cat", INSTANCE, "user1");
    store.delete("cat", INSTANCE, "user1");
    assertThat(store.find("cat", INSTANCE, "user1")).isEmpty();
  }

  @Test
  @DisplayName("delete: idempotent for non-existent group")
  void delete_nonExistent() {
    assertThatCodeDoesNotThrow(() -> store.delete("cat", INSTANCE, "nobody"));
  }

  @Test
  @DisplayName("list: returns empty set for instance with no groups")
  void list_emptyInstance() {
    assertThat(store.list("nonexistent", INSTANCE)).isEmpty();
  }

  @Test
  @DisplayName("list: returns group usernames for instance")
  void list_withGroups() {
    store.create("cat", INSTANCE, "user1", "pass1");
    store.create("cat", INSTANCE, "user2", "pass2");
    assertThat(store.list("cat", INSTANCE)).containsExactlyInAnyOrder("user1", "user2");
  }

  @Test
  @DisplayName("instance isolation: same username in different instances are separate groups")
  void instanceIsolation() {
    store.create("cat", "inst-a", "shared", "pass-a");
    store.create("cat", "inst-b", "shared", "pass-b");
    assertThat(store.find("cat", "inst-a", "shared").get().password()).isEqualTo("pass-a");
    assertThat(store.find("cat", "inst-b", "shared").get().password()).isEqualTo("pass-b");
    assertThat(store.list("cat", "inst-a")).containsExactly("shared");
    assertThat(store.list("cat", "inst-b")).containsExactly("shared");
  }

  @Test
  @DisplayName("category isolation: same username in different categories are separate groups")
  void categoryIsolation() {
    store.create("cat-a", INSTANCE, "shared", "pass-a");
    store.create("cat-b", INSTANCE, "shared", "pass-b");
    assertThat(store.find("cat-a", INSTANCE, "shared").get().password()).isEqualTo("pass-a");
    assertThat(store.find("cat-b", INSTANCE, "shared").get().password()).isEqualTo("pass-b");
    assertThat(store.list("cat-a", INSTANCE)).containsExactly("shared");
    assertThat(store.list("cat-b", INSTANCE)).containsExactly("shared");
  }

  @Test
  @DisplayName("findInstanceNames: returns empty for non-existent category")
  void findInstanceNames_nonExistentCategory() {
    assertThat(store.findInstanceNames("nonexistent", "user")).isEmpty();
  }

  @Test
  @DisplayName("findInstanceNames: returns empty for non-existent username")
  void findInstanceNames_nonExistentUser() {
    store.create("cat", "inst-a", "user1", "pass1");
    assertThat(store.findInstanceNames("cat", "nonexistent")).isEmpty();
  }

  @Test
  @DisplayName("findInstanceNames: returns instance names where username's group exists")
  void findInstanceNames_returnsInstanceNames() {
    store.create("cat", "inst-a", "user1", "pass-a");
    store.create("cat", "inst-b", "user1", "pass-b");
    store.create("cat", "inst-c", "user2", "pass-c");
    assertThat(store.findInstanceNames("cat", "user1"))
        .containsExactlyInAnyOrder("inst-a", "inst-b");
  }

  @Test
  @DisplayName("saveGroupHex/findGroupHex round-trip; null without hex; cleared on removal")
  void groupHexRoundTrip_nullWithoutHex_clearedOnRemoval() {
    store.create("cat", INSTANCE, "user1", "pass1");
    assertThat(store.findGroupHex("cat", INSTANCE, "user1"))
        .as("group created without hex must read back null")
        .isNull();

    store.saveGroupHex("cat", INSTANCE, "user1", "aaaabbbb");
    assertThat(store.findGroupHex("cat", INSTANCE, "user1")).isEqualTo("aaaabbbb");

    store.saveGroupHex("cat", INSTANCE, "user1", "ccccdddd");
    assertThat(store.findGroupHex("cat", INSTANCE, "user1"))
        .as("re-saving hex must overwrite (last write wins)")
        .isEqualTo("ccccdddd");

    assertThat(store.findGroupHex("cat", INSTANCE, "nobody")).isNull();
    assertThatThrownBy(() -> store.saveGroupHex("cat", INSTANCE, "nobody", "aaaabbbb"))
        .isInstanceOf(SystemException.class);

    store.delete("cat", INSTANCE, "user1");
    assertThat(store.findGroupHex("cat", INSTANCE, "user1"))
        .as("hex lives on the group - gone when the group is gone")
        .isNull();
  }

  @Test
  @DisplayName("groupHex key space is isolated by category and instance")
  void groupHex_keySpaceIsolation() {
    store.create("cat-a", "inst-a", "shared", "pass-a");
    store.create("cat-a", "inst-b", "shared", "pass-b");
    store.create("cat-b", "inst-a", "shared", "pass-c");

    store.saveGroupHex("cat-a", "inst-a", "shared", "aaaa0000");
    store.saveGroupHex("cat-a", "inst-b", "shared", "bbbb0000");
    store.saveGroupHex("cat-b", "inst-a", "shared", "cccc0000");

    assertThat(store.findGroupHex("cat-a", "inst-a", "shared")).isEqualTo("aaaa0000");
    assertThat(store.findGroupHex("cat-a", "inst-b", "shared")).isEqualTo("bbbb0000");
    assertThat(store.findGroupHex("cat-b", "inst-a", "shared")).isEqualTo("cccc0000");
  }

  private void assertThatCodeDoesNotThrow(Runnable action) {
    try {
      action.run();
    } catch (Exception e) {
      throw new AssertionError("Expected no exception", e);
    }
  }
}
