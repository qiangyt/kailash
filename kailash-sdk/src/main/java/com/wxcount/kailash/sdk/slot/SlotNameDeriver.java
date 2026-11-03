/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.SystemException;
import java.util.UUID;
import java.util.function.Predicate;

public final class SlotNameDeriver {

  public static final String GROUP_PREFIX = "kg-";

  private static final String UNDERSCORE_PREFIX = "kg_";

  public static final int HEX_LENGTH = 8;

  private static final int WINDOWS = 4;

  private SlotNameDeriver() {}

  public static String derive(String slotId, String suffix, Predicate<String> existsFn) {
    return allocateHex(slotId, suffix, existsFn);
  }

  public static String hexOf(String derivedName) {
    if (derivedName == null
        || !(derivedName.startsWith(GROUP_PREFIX) || derivedName.startsWith(UNDERSCORE_PREFIX))
        || derivedName.length() < GROUP_PREFIX.length() + HEX_LENGTH) {
      throw new IllegalArgumentException(
          "hexOf expects a derived slot name (kg-/kg_ + 8hex, total >= "
              + (GROUP_PREFIX.length() + HEX_LENGTH)
              + " chars), got: "
              + derivedName);
    }
    return derivedName.substring(GROUP_PREFIX.length(), GROUP_PREFIX.length() + HEX_LENGTH);
  }

  private static String allocateHex(String slotId, String suffix, Predicate<String> existsFn) {
    StringBuilder hexPool = new StringBuilder(stripToHex(slotId));
    while (hexPool.length() < WINDOWS * HEX_LENGTH) {
      hexPool.append(UUID.randomUUID().toString().replace("-", ""));
    }
    for (int window = 0; window < WINDOWS; window++) {
      String hex = hexPool.substring(window * HEX_LENGTH, (window + 1) * HEX_LENGTH);
      String candidate =
          suffix == null || suffix.isEmpty()
              ? GROUP_PREFIX + hex
              : GROUP_PREFIX + hex + "-" + suffix;
      if (!existsFn.test(candidate)) {
        return candidate;
      }
    }
    throw new SystemException(
        SystemErrorCode.ILLEGAL_STATE,
        "8hex allocation failed: all 4 candidate windows for slotId=" + slotId + " collided");
  }

  private static String stripToHex(String value) {
    StringBuilder sb = new StringBuilder(value.length());
    for (char c : value.toCharArray()) {
      if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')) {
        sb.append(c);
      } else if (c >= 'A' && c <= 'F') {
        sb.append(Character.toLowerCase(c));
      }
    }
    return sb.toString();
  }
}
