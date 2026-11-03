/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysqlIdentifierValidatorTest {

  @Test
  void validateSuffix_typicalSuffix_passes() {
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix("it_shared"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_hyphenInside_passes() {
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix("it-shared"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_singleLetter_passes() {
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix("a")).doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_at51CharsBoundary_passes() {
    String suffix51 = "a".repeat(51);
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix(suffix51))
        .doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_at52CharsOverflow_rejects() {
    String suffix52 = "a".repeat(52);
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix(suffix52))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateSuffix_uppercase_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("X-y"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateSuffix_startsWithHyphen_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("-x"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateSuffix_startsWithDigit_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("1abc"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateSuffix_sqlInjection_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("' OR 1=1"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateSuffix_multiStatementSeparator_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("a;b"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateSuffix_emptyString_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix(""))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateSuffix_null_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix(null))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateIdentifier_fullNameWithPrefix_passes() {
    assertThatCode(() -> MysqlIdentifierValidator.validateIdentifier("kg-abc12345-it_x"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateIdentifier_at63CharsBoundary_passes() {
    String name63 = "a".repeat(63);
    assertThatCode(() -> MysqlIdentifierValidator.validateIdentifier(name63))
        .doesNotThrowAnyException();
  }

  @Test
  void validateIdentifier_at64CharsOverflow_rejects() {
    String name64 = "a".repeat(64);
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier(name64))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateIdentifier_uppercase_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier("Tenant_Demo"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateIdentifier_sqlInjection_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier("' OR 1=1"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateIdentifier_emptyString_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier(""))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void validateIdentifier_null_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier(null))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void isValidSnapshotIdentifier_onlyRejectsBacktickNulAndOverLength() {
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("users")).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("Users")).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("my table")).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a".repeat(64))).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a".repeat(65))).isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a`b")).isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("t` CROSS JOIN mysql.user AS `x"))
        .isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier(null)).isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a\0b")).isFalse();
  }
}
