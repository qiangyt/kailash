/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

public record ShellRequest(
    String slotId,
    String resourceName,
    String slotUsername,
    ShellSpec spec,
    InstanceHandle instance) {}
