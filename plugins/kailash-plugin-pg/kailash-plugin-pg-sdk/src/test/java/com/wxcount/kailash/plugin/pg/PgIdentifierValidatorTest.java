/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgIdentifierValidatorTest {

  @Test
  void validate_simpleName_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("tenant_demo")).doesNotThrowAnyException();
  }

  @Test
  void validate_singleLetterUnderscore_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("a")).doesNotThrowAnyException();
  }

  @Test
  void validate_startsWithUnderscore_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("_abc")).doesNotThrowAnyException();
  }

  @Test
  void validate_uppercaseAndDigits_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("Tenant_Demo_123"))
        .doesNotThrowAnyException();
  }

  @Test
  void validate_at63CharsBoundary_passes() {

    String name63 = "a".repeat(63);
    assertThatCode(() -> PgIdentifierValidator.validate(name63)).doesNotThrowAnyException();
  }

  @Test
  void validate_at64CharsOverflow_rejects() {

    String name64 = "a".repeat(64);
    assertThatThrownBy(() -> PgIdentifierValidator.validate(name64))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validate_sqlInjection_rejects() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("' OR 1=1"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validate_multiStatementSeparator_rejects() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("a;b"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validate_emptyString_rejects() {
    assertThatThrownBy(() -> PgIdentifierValidator.validate(""))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validate_null_rejects() {
    assertThatThrownBy(() -> PgIdentifierValidator.validate(null))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validate_startsWithDigit_rejects() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("1abc"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validate_containsHyphen_rejects() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("tenant-demo"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }
}
