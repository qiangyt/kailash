/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.regex.Pattern;

public final class RabbitmqIdentifierValidator {

  private static final Pattern SUFFIX = Pattern.compile("^[a-z][a-z0-9_-]{0,50}$");

  private static final Pattern IDENTIFIER = Pattern.compile("^[a-z][a-z0-9_-]{0,62}$");

  private RabbitmqIdentifierValidator() {

  }

  public static String validateSuffix(String suffix) {
    if (suffix == null || !SUFFIX.matcher(suffix).matches()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "invalid rabbitmq vhost name suffix: " + suffix);
    }
    return suffix;
  }

  public static String validateIdentifier(String name) {
    if (name == null || !IDENTIFIER.matcher(name).matches()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "invalid rabbitmq identifier: " + name);
    }
    return name;
  }
}
