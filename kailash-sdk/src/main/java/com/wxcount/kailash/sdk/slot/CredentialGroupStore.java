/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.Optional;
import java.util.Set;

public interface CredentialGroupStore {

  record GroupCredentials(String username, String password) {}

  Optional<GroupCredentials> find(String category, String instanceName, String username);

  void create(String category, String instanceName, String username, String password);

  void increment(String category, String instanceName, String username);

  boolean decrementAndRemoveIfZero(String category, String instanceName, String username);

  void delete(String category, String instanceName, String username);

  Set<String> list(String category, String instanceName);

  Set<String> findInstanceNames(String category, String username);

  default void saveGroupHex(String category, String instanceName, String username, String hex) {

  }

  default String findGroupHex(String category, String instanceName, String username) {
    return null;
  }
}
