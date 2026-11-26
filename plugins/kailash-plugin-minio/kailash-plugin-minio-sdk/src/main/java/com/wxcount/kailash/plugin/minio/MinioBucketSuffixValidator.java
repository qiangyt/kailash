/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import java.util.regex.Pattern;

/**
 * MinIO bucket suffix validator (fail-fast at the acquire boundary).
 *
 * <p>Rules: lowercase letters/digits/hyphens, length 1-51 ({@code kg-<8hex>-} takes 12 characters,
 * the S3 limit is 63), and it must not start or end with a hyphen. Follows the {@code
 * PgIdentifierValidator} pattern of a standalone validator class.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class MinioBucketSuffixValidator {

  /** Maximum suffix length (63 - len("kg-") - 8 - len("-") = 51). */
  static final int MAX_SUFFIX_LENGTH = 51;

  private static final Pattern SUFFIX_PATTERN =
      Pattern.compile("^[a-z0-9]([a-z0-9-]{0,49}[a-z0-9])?$");

  private MinioBucketSuffixValidator() {

  }

  /**
   * Validates the bucket suffix.
   *
   * @param suffix the bucket suffix (relative to the group prefix)
   * @return the original string (validation passed)
   * @throws BadRequestException if invalid (null, empty, too long, illegal characters, or a
   *     leading/trailing hyphen)
   */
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
