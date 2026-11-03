/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RabbitmqIdentifierValidatorTest {

  @Test
  void validateSuffix_validForms_accepted() {
    assertThat(RabbitmqIdentifierValidator.validateSuffix("it_shared")).isEqualTo("it_shared");
    assertThat(RabbitmqIdentifierValidator.validateSuffix("a")).isEqualTo("a");
    assertThat(RabbitmqIdentifierValidator.validateSuffix("e2e-rabbit_x1"))
        .isEqualTo("e2e-rabbit_x1");
  }

  @Test
  void validateSuffix_invalidForms_rejected() {
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix(null))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix(""))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("1abc"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("UPPER"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a b"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a;b"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a/b"))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a".repeat(52)))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void validateIdentifier_validAndInvalid() {
    assertThat(RabbitmqIdentifierValidator.validateIdentifier("kg-aaaabbbb-it_x"))
        .isEqualTo("kg-aaaabbbb-it_x");
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateIdentifier(null))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateIdentifier("kg/x"))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateIdentifier("a".repeat(64)))
        .isInstanceOf(BadRequestException.class);
  }
}
