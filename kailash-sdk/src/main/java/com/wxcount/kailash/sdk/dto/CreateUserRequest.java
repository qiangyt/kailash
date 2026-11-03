/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.kailash.sdk.validation.NotWeakPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateUserRequest(
    @NotBlank String username,
    @NotBlank String nickName,
    @NotBlank @Size(min = 8) @NotWeakPassword String password,
    @NotBlank String role,
    @Size(max = 64) String tenantId,
    @Size(max = 16) String agentPool) {}
