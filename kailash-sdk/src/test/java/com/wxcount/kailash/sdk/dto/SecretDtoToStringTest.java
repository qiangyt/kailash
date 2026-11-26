/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretDtoToStringTest {

  private static final String SECRET = "s3cr3t-Passw0rd!";

  @Test
  @DisplayName("LoginRequest.toString 不含密码明文（username 保留可诊断）")
  void loginRequestMasksPassword() {
    String text = new LoginRequest("root", SECRET).toString();
    assertFalse(text.contains(SECRET), "LoginRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
    assertTrue(text.contains("root"), "username 应保留可诊断: " + text);
  }

  @Test
  @DisplayName("CreateUserRequest.toString 不含密码明文")
  void createUserRequestMasksPassword() {
    String text =
        new CreateUserRequest("alice", "Alice", SECRET, "TENANT_USER", "t1", "pool1").toString();
    assertFalse(text.contains(SECRET), "CreateUserRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
    assertTrue(text.contains("alice"), "username 应保留可诊断: " + text);
  }

  @Test
  @DisplayName("ChangePasswordRequest.toString 不含新密码明文")
  void changePasswordRequestMasksPassword() {
    String text = new ChangePasswordRequest(SECRET).toString();
    assertFalse(text.contains(SECRET), "ChangePasswordRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
  }

  @Test
  @DisplayName("ChangeOwnPasswordRequest.toString 不含旧/新密码明文")
  void changeOwnPasswordRequestMasksPasswords() {
    String text = new ChangeOwnPasswordRequest("old-" + SECRET, "new-" + SECRET).toString();
    assertFalse(text.contains(SECRET), "ChangeOwnPasswordRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
  }

  @Test
  @DisplayName("LoginResult.toString 不含 token 明文（响应体同样进 DEBUG 日志）")
  void loginResultMasksToken() {
    String text =
        new LoginResult("jwt-" + SECRET, java.time.Instant.parse("2026-11-22T00:00:00Z"))
            .toString();
    assertFalse(text.contains(SECRET), "LoginResult.toString 泄漏 token: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
  }

  @Test
  @DisplayName("null 安全：secret 字段为 null 时不抛（打 null 而非 ***）")
  void nullSecretsDoNotThrow() {
    assertTrue(new LoginRequest(null, null).toString().contains("null"));
    assertTrue(new ChangePasswordRequest(null).toString().contains("null"));
    assertTrue(new LoginResult(null, null).toString().contains("null"));

    assertTrue(new ChangeOwnPasswordRequest(null, null).toString().contains("null"));
    assertTrue(
        new CreateUserRequest(null, null, null, null, null, null).toString().contains("null"));
  }
}
