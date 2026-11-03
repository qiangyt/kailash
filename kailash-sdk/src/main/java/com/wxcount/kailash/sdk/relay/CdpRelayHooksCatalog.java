/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;

public final class CdpRelayHooksCatalog {

  private CdpRelayHooksCatalog() {}

  public static Map<String, CdpRelayHooks> loadByCategory() {
    return loadByCategory(ServiceLoader.load(CdpRelayHooksProvider.class));
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  static Map<String, CdpRelayHooks> loadByCategory(Iterable<CdpRelayHooksProvider> providers) {
    Map<String, CdpRelayHooks> byCategory = new HashMap<>();
    for (CdpRelayHooksProvider provider : providers) {
      CdpRelayHooks previous = byCategory.putIfAbsent(provider.category(), provider.hooks());
      if (previous != null) {
        throw new InternalErrorException(
            SystemErrorCode.CONFIGURATION_ERROR,
            "duplicate CdpRelayHooksProvider for category: " + provider.category());
      }
    }
    return Map.copyOf(byCategory);
  }
}
