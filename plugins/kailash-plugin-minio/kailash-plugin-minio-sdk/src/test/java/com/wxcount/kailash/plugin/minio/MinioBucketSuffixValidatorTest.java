/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioBucketSuffixValidatorTest {

  @Test
  void validSuffixes_pass() {
    assertThat(MinioBucketSuffixValidator.validate("main")).isEqualTo("main");
    assertThat(MinioBucketSuffixValidator.validate("tenant-e2e-kb")).isEqualTo("tenant-e2e-kb");
    assertThat(MinioBucketSuffixValidator.validate("a")).isEqualTo("a");
    assertThat(MinioBucketSuffixValidator.validate("a1-b2")).isEqualTo("a1-b2");
  }

  @Test
  void invalidSuffixes_failFast() {
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("Tenant_kb"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("-ab"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("ab-"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate(""))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate(null))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("a".repeat(52)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("51");
  }
}
