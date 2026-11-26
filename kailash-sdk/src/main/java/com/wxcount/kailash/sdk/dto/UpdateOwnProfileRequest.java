/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * Self-service profile update request ({@code PATCH /api/users/me}, any authenticated user may
 * change only themselves): both username/nickname are <strong>optional</strong>, with at least one
 * field provided (kailash/docs/superpowers/specs/2026-09-02-kailash-simple-ui-design.md §2 decision
 * 13 — the profile dialog changes username/nickname; roles cannot be self-changed, hence they are
 * not in the field set).
 *
 * <p><b>Layered validation</b> (unlike {@link CreateUserRequest}'s required-field pattern): both
 * fields are optional and carry no {@code @NotBlank} — the bean validation layer only admits
 * shapes, while all semantic validation lives in the service: ① both fields null/blank-only → 400
 * {@code kailash.invalid_argument} ("at least one field" is a cross-field check that jakarta
 * single-field annotations cannot express); ② a field that is blank on its own counts as "not
 * provided" and the other field updates normally; ③ values are trimmed before persistence; ④
 * uniqueness conflicts yield 409 ({@code username_taken}/{@code nickname_taken}, the same error
 * codes as create). Length constraints align with {@link CreateUserRequest} (no {@code @Size}; the
 * column length of 64 is backed by the DB constraint).
 *
 * @param username the new username (optional, globally unique)
 * @param nickName the new nickname (optional, globally unique)
 * @author kailash-sdk
 * @since 1.0
 */
public record UpdateOwnProfileRequest(String username, String nickName) {}
