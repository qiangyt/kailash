/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.regex.Pattern;

public final class EsIndexSuffixValidator {

  static final int MAX_SUFFIX_LENGTH = 243;

  private static final Pattern SUFFIX_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,242}$");

  private EsIndexSuffixValidator() {

  }

  public static String validate(String suffix) {
    if (suffix == null || suffix.isEmpty()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "es index suffix must not be blank");
    }
    if (suffix.length() > MAX_SUFFIX_LENGTH) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "es index suffix too long: "
              + suffix.length()
              + " > "
              + MAX_SUFFIX_LENGTH
              + " (kg-<8hex>- prefix takes 12 chars, ES index name limit 255)");
    }
    if (!SUFFIX_PATTERN.matcher(suffix).matches()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "es index suffix invalid: "
              + suffix
              + " (only lowercase letters/digits/hyphens/underscores allowed, and must not start with hyphen/underscore)");
    }
    return suffix;
  }
}
