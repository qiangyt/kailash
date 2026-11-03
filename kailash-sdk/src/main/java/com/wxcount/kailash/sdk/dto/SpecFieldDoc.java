/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SpecFieldDoc(
    @JsonProperty("name") String name,
    @JsonProperty("jsonType") String jsonType,
    @JsonProperty("required") boolean required,
    @JsonProperty("description") String description) {}
