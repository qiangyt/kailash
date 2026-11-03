/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public final class NotWeakPasswordValidator
    implements ConstraintValidator<NotWeakPassword, String> {

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    return !WeakPasswordBlacklist.isWeak(value);
  }
}
