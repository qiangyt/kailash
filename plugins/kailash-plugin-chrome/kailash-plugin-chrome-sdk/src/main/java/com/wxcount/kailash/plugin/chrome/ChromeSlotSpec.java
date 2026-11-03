/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@JsonTypeName("chrome")
public class ChromeSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Optional SOCKS5 proxy port for this browser context (per-context egress via the "
              + "kailash tunnel); null = direct connection.")
  @Min(1)
  @Max(65_535)
  private Integer proxyPort;

  @JsonProperty("proxyPort")
  public Integer proxyPort() {
    return proxyPort;
  }

  @JsonProperty("proxyPort")
  public void setProxyPort(Integer proxyPort) {
    this.proxyPort = proxyPort;
  }

  @Override
  public String category() {
    return "chrome";
  }

  @Override
  public String resourceName(String slotId) {
    return "ctx-" + slotId;
  }
}
