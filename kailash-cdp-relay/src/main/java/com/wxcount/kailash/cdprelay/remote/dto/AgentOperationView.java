/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

public record AgentOperationView(
    String id, String slotId, String op, String instanceName, String payload) {}
