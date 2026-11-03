/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

public final class KailashRedisSupport {

  private KailashRedisSupport() {}

  public static Integer parseDatabase(String resourceName) {
    if (resourceName == null) {
      return null;
    }
    return Integer.parseInt(resourceName);
  }
}
