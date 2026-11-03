/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.admin.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminClient;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminSession;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetInstanceClients;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetManagementException;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class AdminService {

  private final InstanceCatalog catalog;
  private final HatchetInstanceClients instanceClients;

  public AdminService(InstanceCatalog catalog, HatchetInstanceClients instanceClients) {
    this.catalog = catalog;
    this.instanceClients = instanceClients;
  }

  public void deleteTenantBySlug(String slug) {

    InstanceHandle instance = resolveSoleInstance();

    try (HatchetAdminSession session = instanceClients.adminFor(instance).openSession()) {
      HatchetAdminClient.TenantInfo tenant =
          session
              .findTenantBySlug(slug)
              .orElseThrow(
                  () ->
                      new NotFoundException(
                          KailashErrorCode.TENANT_NOT_FOUND, "tenant not found by slug: " + slug));

      try {
        session.deleteTenant(tenant.id());
        log.info(
            "[admin-service] delete tenant ok: instance={}, slug={}, tenantId={}",
            instance.name(),
            slug,
            tenant.id());
      } catch (HatchetManagementException e) {
        if (e.getStatus() != null && e.getStatus() == 404) {

          throw new NotFoundException(
              KailashErrorCode.TENANT_NOT_FOUND, "tenant not found by slug: " + slug);
        }
        log.error(
            "[admin-service] delete tenant failed: instance={}, slug={}, tenantId={}, status={}",
            instance.name(),
            slug,
            tenant.id(),
            e.getStatus(),
            e);
        throw new InternalErrorException(
            KailashErrorCode.INTERNAL_ERROR, "delete hatchet tenant failed: " + e.getMessage(), e);
      }
    }
  }

  private InstanceHandle resolveSoleInstance() {
    List<InstanceHandle> instances = catalog.list(HatchetSlotDriver.CATEGORY_ID);
    if (instances.isEmpty()) {
      throw new ServiceUnavailableException(
          SlotErrorCode.NO_AVAILABLE_INSTANCE,
          "no registered hatchet instance — register one via PUT /api/categories/hatchet/instances/"
              + "<name> to enable tenant management (no fallback: no silent degradation)");
    }
    if (instances.size() > 1) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "multiple hatchet instances registered ("
              + instances.size()
              + ") — the admin endpoint resolves tenants by slug across a single instance and does"
              + " not yet support instance selection (documented boundary); deregister to exactly"
              + " one instance or manage tenants on the instance directly");
    }
    return instances.get(0);
  }
}
