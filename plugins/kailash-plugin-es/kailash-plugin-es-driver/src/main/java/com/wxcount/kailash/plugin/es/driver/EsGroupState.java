/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.SlotNameDeriver;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.extern.slf4j.Slf4j;

@Slf4j
final class EsGroupState {

  private final Object mutex = new Object();

  private final CredentialGroupStore groupStore;

  private final String categoryId;

  private final ConcurrentMap<String, CredentialGroupRegistry> groupsByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<String, ConcurrentMap<String, String>> groupHexesByInstance =
      new ConcurrentHashMap<>();

  EsGroupState(CredentialGroupStore groupStore, String categoryId) {
    this.groupStore = groupStore;
    this.categoryId = categoryId;
  }

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  <T> T withLock(java.util.function.Supplier<T> action) {
    synchronized (mutex) {
      return action.get();
    }
  }

  CredentialGroupRegistry groupsFor(InstanceHandle instance) {
    String instanceName = instance.name();
    return groupsByInstance.computeIfAbsent(
        instanceName, k -> new CredentialGroupRegistry(this.categoryId, k, groupStore));
  }

  ConcurrentMap<String, String> groupHexesFor(String instanceName) {
    return groupHexesByInstance.computeIfAbsent(instanceName, k -> new ConcurrentHashMap<>());
  }

  String resolveReuseGroupHex(
      String instanceName, String username, ConcurrentMap<String, String> groupHexes) {
    String groupHex = groupHexes.get(username);
    if (groupHex == null) {
      groupHex = groupStore.findGroupHex(this.categoryId, instanceName, username);
      if (groupHex != null) {
        groupHexes.put(username, groupHex);
        log.info(
            "[es-driver] reused group hex back-filled from store: user={}, instance={}, hex={}",
            username,
            instanceName,
            groupHex);
      }
    }
    if (groupHex == null) {
      log.warn(
          "[es-driver] reused credential group {} on instance {} missing group hex in both"
              + " driver cache and store (legacy group created before hex persistence or"
              + " inconsistent state), failing fast",
          username,
          instanceName);
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "elasticsearch reused credential group "
              + username
              + " on instance "
              + instanceName
              + " is missing group hex (not in driver cache nor credential group store,"
              + " please investigate)");
    }
    return groupHex;
  }

  void persistNewGroupHex(
      InstanceHandle instance,
      String username,
      String groupHex,
      ConcurrentMap<String, String> groupHexes) {
    groupStore.saveGroupHex(this.categoryId, instance.name(), username, groupHex);
    groupHexes.put(username, groupHex);
  }

  void removeGroupHex(String instanceName, String username) {
    groupHexesFor(instanceName).remove(username);
  }
}
