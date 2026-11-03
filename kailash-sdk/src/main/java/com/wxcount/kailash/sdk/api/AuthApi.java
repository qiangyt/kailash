/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.LoginResult;

public interface AuthApi {

  LoginResult login(String username, String password);

  void logout(String token);
}
