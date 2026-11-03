/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.auth;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.error.AuthErrorCode;

public final class AuthContext {

  public record CurrentUser(String userId, String username, UserRole role, String tenantId) {}

  private static final ThreadLocal<CurrentUser> STORE = new ThreadLocal<>();

  private AuthContext() {}

  public static void set(String userId, String username, UserRole role) {
    STORE.set(new CurrentUser(userId, username, role, null));
  }

  public static void set(CurrentUser current) {
    STORE.set(current);
  }

  public static CurrentUser get() {
    CurrentUser current = STORE.get();
    if (current == null) {
      throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
    }
    return current;
  }

  public static void clear() {
    STORE.remove();
  }
}
