/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category")
public abstract class SlotSpec {

  public abstract String category();

  public abstract String resourceName(String slotId);

  @SuppressWarnings("PMD.EmptyMethodInAbstractClassShouldBeAbstract")
  public SeedSpec seed() {
    return null;
  }

  @Schema(
      description =
          "Optional credential group to join: slots acquired with the same username share one "
              + "account (sharing semantics per driver). Drivers that do not support groups fail "
              + "fast on a non-null value.")
  private SlotCredentials requestedCredentials;

  @Schema(
      description =
          "Whether the driver materializes the primary resource at acquire. Tri-state Boolean: "
              + "null = driver default (per-driver, documented in each plugin README); explicit "
              + "true/false = consumer override, unsupported values fail fast with 400.")
  private Boolean precreateResource;

  @Schema(
      description =
          "Optional resource version (null = plugin default), e.g. \"8.4\" for mysql. Validated "
              + "against the driver's supportedVersions() and used as a placement filter on "
              + "matching healthy instances.")
  private String version;

  @Schema(
      description =
          "Required slot TTL in seconds (min 1; capped by kailash.slot.max-timeout, default 1h). "
              + "The slot is reclaimed automatically when its deadline expires.")
  @NotNull
  private Integer timeoutSeconds;

  @Schema(
      description =
          "Required caller application id (max 64 chars) - which suite is using the slot, e.g. "
              + "qc-e2e / code-it; audit attribution dimension.")
  @NotBlank
  @Size(max = 64)
  private String callerApp;

  @Schema(
      description =
          "Required caller run id (max 64 chars) - which run of the suite is using the slot "
              + "(pytest run / mvn IT / CI run); audit attribution dimension.")
  @NotBlank
  @Size(max = 64)
  private String callerRun;

  @JsonProperty("requestedCredentials")
  public SlotCredentials requestedCredentials() {
    return requestedCredentials;
  }

  @JsonProperty("requestedCredentials")
  public void setRequestedCredentials(SlotCredentials requestedCredentials) {
    this.requestedCredentials = requestedCredentials;
  }

  @JsonProperty("precreateResource")
  public Boolean precreateResource() {
    return precreateResource;
  }

  @JsonProperty("precreateResource")
  public void setPrecreateResource(Boolean precreateResource) {
    this.precreateResource = precreateResource;
  }

  @JsonProperty("version")
  public String version() {
    return version;
  }

  @JsonProperty("version")
  public void setVersion(String version) {
    this.version = version;
  }

  @JsonProperty("timeoutSeconds")
  public Integer timeoutSeconds() {
    return timeoutSeconds;
  }

  @JsonProperty("timeoutSeconds")
  public void setTimeoutSeconds(Integer timeoutSeconds) {
    this.timeoutSeconds = timeoutSeconds;
  }

  @JsonProperty("callerApp")
  public String callerApp() {
    return callerApp;
  }

  @JsonProperty("callerApp")
  public void setCallerApp(String callerApp) {
    this.callerApp = callerApp;
  }

  @JsonProperty("callerRun")
  public String callerRun() {
    return callerRun;
  }

  @JsonProperty("callerRun")
  public void setCallerRun(String callerRun) {
    this.callerRun = callerRun;
  }
}
