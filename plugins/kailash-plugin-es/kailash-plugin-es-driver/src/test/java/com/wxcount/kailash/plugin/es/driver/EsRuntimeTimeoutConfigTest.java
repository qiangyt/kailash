/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.core5.util.Timeout;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EsRuntimeTimeoutConfigTest {

  @Test
  void requestTimeoutConfig_connect5sResponse10s() {
    RequestConfig.Builder builder = RequestConfig.custom();
    EsRuntime.REQUEST_TIMEOUT_CONFIG.accept(builder);
    RequestConfig built = builder.build();

    assertThat(built.getConnectTimeout()).isEqualTo(Timeout.ofSeconds(5));
    assertThat(built.getResponseTimeout()).isEqualTo(Timeout.ofSeconds(10));
  }
}
