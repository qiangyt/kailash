/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.TenantResponse;
import java.util.List;

public interface TenantsApi {

  List<TenantResponse> listTenants();

  TenantResponse createTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota);

  TenantResponse updateTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota);
}
