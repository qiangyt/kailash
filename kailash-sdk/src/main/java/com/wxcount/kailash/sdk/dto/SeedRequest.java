/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

public record SeedRequest(
    String slotId,
    String resourceName,
    SlotCredentials slotCredentials,
    String endpoint,
    InstanceHandle instance) {}
