/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.admin.controller;

import com.wxcount.kailash.plugin.hatchet.admin.facade.AdminFacade;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/hatchet")
@Tag(name = "hatchet admin", description = "Hatchet tenant management endpoints")
public class AdminController {

  private final AdminFacade facade;

  public AdminController(AdminFacade facade) {
    this.facade = facade;
  }

  @Operation(
      operationId = "deleteHatchetTenantBySlug",
      summary = "Soft delete hatchet tenant by slug")
  @DeleteMapping("/tenants/{slug}")
  public ResponseEntity<Void> deleteTenant(@PathVariable String slug) {
    facade.deleteTenantBySlug(slug);
    return ResponseEntity.noContent().build();
  }
}
