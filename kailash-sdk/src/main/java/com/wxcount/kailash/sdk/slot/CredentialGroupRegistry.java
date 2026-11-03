/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore.GroupCredentials;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

public final class CredentialGroupRegistry {

  private final String category;
  private final String instanceName;
  private final CredentialGroupStore store;

  public CredentialGroupRegistry(String category, String instanceName, CredentialGroupStore store) {
    this.category = category;
    this.instanceName = instanceName;
    this.store = store;
  }

  public record GroupMembership(String username, String password, boolean newGroup) {}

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
            SystemErrorCode.INVALID_ARGUMENT,
            "requestedCredentials must carry username+password, got: " + requested);
      }
      Optional<GroupCredentials> existing =
          store.find(category, instanceName, requested.username());
      if (existing.isPresent()) {
        if (!existing.get().password().equals(requested.password())) {
          throw new BadRequestException(
              SystemErrorCode.INVALID_ARGUMENT,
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

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public boolean leaveGroup(String username) {
    synchronized (this) {
      return store.decrementAndRemoveIfZero(category, instanceName, username);
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void confirmJoin(String username) {
    synchronized (this) {
      store.increment(category, instanceName, username);
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void abandonGroup(String username) {
    synchronized (this) {
      store.delete(category, instanceName, username);
    }
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  Set<String> debugGroups() {
    synchronized (this) {
      return store.list(category, instanceName);
    }
  }
}
