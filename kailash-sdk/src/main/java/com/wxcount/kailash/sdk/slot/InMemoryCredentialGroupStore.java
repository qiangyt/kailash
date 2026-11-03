/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.SystemException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public final class InMemoryCredentialGroupStore implements CredentialGroupStore {

  private record GroupState(String username, String password, AtomicInteger count) {}

  @SuppressWarnings("PMD.ImmutableRecord")
  private final Map<String, Map<String, Map<String, GroupState>>> groups =
      new ConcurrentHashMap<>();

  private final Map<String, String> groupHexes = new ConcurrentHashMap<>();

  @Override
  public Optional<GroupCredentials> find(String category, String instanceName, String username) {
    GroupState state = stateOf(category, instanceName, username);
    return state == null
        ? Optional.empty()
        : Optional.of(new GroupCredentials(state.username(), state.password()));
  }

  @Override
  public void create(String category, String instanceName, String username, String password) {
    GroupState existing =
        byInstance(category, instanceName)
            .putIfAbsent(username, new GroupState(username, password, new AtomicInteger(0)));
    if (existing != null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "credential group already exists: " + category + "/" + instanceName + "/" + username);
    }
  }

  @Override
  public void increment(String category, String instanceName, String username) {
    requiredState(category, instanceName, username).count().incrementAndGet();
  }

  @Override
  public boolean decrementAndRemoveIfZero(String category, String instanceName, String username) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    GroupState state = byInstance == null ? null : byInstance.get(username);
    if (state == null) {
      throw missingGroup(category, instanceName, username);
    }

    boolean removed = state.count().decrementAndGet() <= 0 && byInstance.remove(username) != null;
    if (removed) {
      groupHexes.remove(hexKey(category, instanceName, username));
    }
    return removed;
  }

  @Override
  public void delete(String category, String instanceName, String username) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    if (byInstance != null) {
      byInstance.remove(username);
      groupHexes.remove(hexKey(category, instanceName, username));
    }
  }

  @Override
  public Set<String> list(String category, String instanceName) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    return byInstance == null ? Set.of() : Set.copyOf(byInstance.keySet());
  }

  @Override
  public Set<String> findInstanceNames(String category, String username) {
    Map<String, Map<String, GroupState>> byCategory = groups.get(category);
    if (byCategory == null) {
      return Set.of();
    }

    return byCategory.entrySet().stream()
        .filter(entry -> entry.getValue().containsKey(username))
        .map(Map.Entry::getKey)
        .collect(Collectors.toUnmodifiableSet());
  }

  @Override
  public void saveGroupHex(String category, String instanceName, String username, String hex) {
    requiredState(category, instanceName, username);
    groupHexes.put(hexKey(category, instanceName, username), hex);
  }

  @Override
  public String findGroupHex(String category, String instanceName, String username) {
    return groupHexes.get(hexKey(category, instanceName, username));
  }

  private static String hexKey(String category, String instanceName, String username) {
    return category + "|" + instanceName + "|" + username;
  }

  private Map<String, GroupState> byInstance(String category, String instanceName) {
    return groups
        .computeIfAbsent(category, key -> new ConcurrentHashMap<>())
        .computeIfAbsent(instanceName, key -> new ConcurrentHashMap<>());
  }

  private Map<String, GroupState> instanceMapOf(String category, String instanceName) {
    Map<String, Map<String, GroupState>> byCategory = groups.get(category);
    return byCategory == null ? null : byCategory.get(instanceName);
  }

  private GroupState stateOf(String category, String instanceName, String username) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    return byInstance == null ? null : byInstance.get(username);
  }

  private GroupState requiredState(String category, String instanceName, String username) {
    GroupState state = stateOf(category, instanceName, username);
    if (state == null) {
      throw missingGroup(category, instanceName, username);
    }
    return state;
  }

  private SystemException missingGroup(String category, String instanceName, String username) {
    return new SystemException(
        SystemErrorCode.ILLEGAL_STATE,
        "credential group does not exist: "
            + category
            + "/"
            + instanceName
            + "/"
            + username
            + " (inconsistent state, please investigate)");
  }
}
