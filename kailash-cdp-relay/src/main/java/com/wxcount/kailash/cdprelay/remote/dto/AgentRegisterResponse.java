/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

public record AgentRegisterResponse(
    String agentId, int heartbeatIntervalSeconds, String sdkVersion) {}
