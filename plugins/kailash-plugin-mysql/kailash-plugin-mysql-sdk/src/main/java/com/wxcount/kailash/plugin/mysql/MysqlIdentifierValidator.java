/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.regex.Pattern;

public final class MysqlIdentifierValidator {

  private static final Pattern SUFFIX = Pattern.compile("^[a-z][a-z0-9_-]{0,50}$");

  private static final Pattern IDENTIFIER = Pattern.compile("^[a-z][a-z0-9_-]{0,62}$");

  private MysqlIdentifierValidator() {

  }

  public static String validateSuffix(String suffix) {
    if (suffix == null || !SUFFIX.matcher(suffix).matches()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "invalid mysql database name suffix: " + suffix);
    }
    return suffix;
  }

  public static String validateIdentifier(String name) {
    if (name == null || !IDENTIFIER.matcher(name).matches()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "invalid mysql identifier: " + name);
    }
    return name;
  }

  public static boolean isValidSnapshotIdentifier(String name) {
    return name != null && name.indexOf('`') < 0 && name.indexOf('\0') < 0 && name.length() <= 64;
  }
}
