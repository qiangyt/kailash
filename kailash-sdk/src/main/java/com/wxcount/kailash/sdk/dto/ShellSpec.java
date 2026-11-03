/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

public record ShellSpec(
    String suffix,
    Boolean precreateResource,
    SlotCredentials requestedCredentials,
    String version,
    Boolean createSchemaPrivilege,
    Integer proxyPort) {}
