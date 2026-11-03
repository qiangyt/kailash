/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.regex.Pattern;

public final class PgIdentifierValidator {

  private static final Pattern PG_IDENTIFIER = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]{0,62}$");

  private PgIdentifierValidator() {

  }

  public static String validate(String name) {
    if (name == null || !PG_IDENTIFIER.matcher(name).matches()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "invalid identifier: " + name);
    }
    return name;
  }
}
