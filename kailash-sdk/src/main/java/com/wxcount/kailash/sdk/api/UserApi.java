/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.UserResponse;
import java.util.List;

public interface UserApi {

  UserResponse create(
      String username,
      String nickName,
      String password,
      UserRole role,
      String tenantId,
      String agentPool);

  List<UserResponse> list();

  void delete(String userId);

  void changePassword(String userId, String newPassword);

  void changeOwnPassword(String oldPassword, String newPassword);

  UserResponse getCurrentUser(String userId);

  UserResponse updateOwnProfile(String userId, String username, String nickName);
}
