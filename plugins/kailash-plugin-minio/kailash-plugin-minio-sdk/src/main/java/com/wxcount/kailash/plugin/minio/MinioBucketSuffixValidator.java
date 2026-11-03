/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import java.util.regex.Pattern;

public final class MinioBucketSuffixValidator {

  static final int MAX_SUFFIX_LENGTH = 51;

  private static final Pattern SUFFIX_PATTERN =
      Pattern.compile("^[a-z0-9]([a-z0-9-]{0,49}[a-z0-9])?$");

  private MinioBucketSuffixValidator() {

  }

  public static String validate(String suffix) {
    if (suffix == null || suffix.isEmpty()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "minio bucket suffix must not be empty");
    }
    if (suffix.length() > MAX_SUFFIX_LENGTH) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "minio bucket suffix too long: "
              + suffix.length()
              + " > "
              + MAX_SUFFIX_LENGTH
              + " (kg-<8hex>- prefix takes 12 chars, S3 limit is 63)");
    }
    if (!SUFFIX_PATTERN.matcher(suffix).matches()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "minio bucket suffix illegal: "
              + suffix
              + " (only lowercase letters/digits/hyphens allowed, and must not start/end with a hyphen)");
    }
    return suffix;
  }
}
