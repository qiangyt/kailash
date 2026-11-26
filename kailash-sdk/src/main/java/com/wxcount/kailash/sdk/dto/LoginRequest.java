/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * login request ({@code POST /api/auth/login}): username + plaintext password (the standard form
 * assuming HTTPS at the transport layer, aligned with the tangka-sdk auth request pattern).
 *
 * <p>Validation (jakarta.validation): both fields are {@code @NotBlank} — empty strings/null are
 * mapped to 400 by {@code GlobalExceptionHandler} and never reach the service password-verification
 * path.
 *
 * <p>{@link #toString()} redaction (the password is always printed as ***): Spring's
 * RequestResponseBodyMethodProcessor prints {@code Read "application/json" to [<object toString>]}
 * at DEBUG log level — a record's automatic toString would write the login password in plaintext
 * into the container log (2026-11-22 redis-pinned redaction e2e evidence: the cdp-relay
 * registration login's helper password leaked through that line). Same pattern as {@link
 * SlotCredentials}.
 *
 * @param username username
 * @param password plaintext password
 * @author kailash-sdk
 * @since 1.0
 */
public record LoginRequest(@NotBlank String username, @NotBlank String password) {

  @Override
  public String toString() {
    return "LoginRequest[username="
        + (username == null ? null : username)
        + ", password="
        + (password == null ? null : "***")
        + "]";
  }
}
