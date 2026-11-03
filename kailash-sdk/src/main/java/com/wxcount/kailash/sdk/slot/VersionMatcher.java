/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.List;

public final class VersionMatcher {

  private VersionMatcher() {}

  @SuppressWarnings("PMD.SimplifyBooleanReturns")
  public static boolean matches(List<String> patterns, String version) {
    for (String p : patterns) {
      if (p == null || p.isBlank()) {
        throw new IllegalArgumentException(
            "supportedVersions pattern must not be blank: " + patterns);
      }
    }
    if (version == null) {
      return true;
    }
    return patterns.stream()
        .anyMatch(
            p ->
                p.endsWith(".*")
                    ? version.startsWith(p.substring(0, p.length() - 1))
                    : p.equals(version));
  }
}
