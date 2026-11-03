/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.admin.facade;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.plugin.hatchet.admin.service.AdminService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class AdminFacade {

  private final AdminService adminService;

  public AdminFacade(AdminService adminService) {
    this.adminService = adminService;
  }

  public void deleteTenantBySlug(String slug) {

    if (AuthContext.get().role() != UserRole.ROOT) {
      throw new ForbiddenException(AuthErrorCode.FORBIDDEN, "hatchet tenant delete requires ROOT");
    }
    adminService.deleteTenantBySlug(slug);
  }
}
