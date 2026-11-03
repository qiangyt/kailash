/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.List;
import java.util.Optional;

public class InstanceCatalogAdapter implements InstanceCatalog {

  private final InstanceRepository instanceRepository;

  public InstanceCatalogAdapter(InstanceRepository instanceRepository) {
    this.instanceRepository = instanceRepository;
  }

  @Override
  public InstanceHandle require(String category, String name) {
    return find(category, name)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "instance not registered: "
                        + category
                        + "/"
                        + name
                        + " (ka_instance row deleted manually or not loaded; existing slots"
                        + " handled per FAILED/retry semantics"));
  }

  @Override
  public Optional<InstanceHandle> find(String category, String name) {
    return instanceRepository
        .findByCategoryAndName(category, name)
        .map(InstanceCatalogAdapter::toHandle);
  }

  @Override
  public List<InstanceHandle> list(String category) {
    return instanceRepository.findByCategory(category).stream()
        .map(InstanceCatalogAdapter::toHandle)
        .toList();
  }

  public static InstanceHandle toHandle(InstanceEntity entity) {
    return new InstanceHandle(
        entity.getName(),
        entity.getCategory(),
        entity.getVersion(),
        entity.getEndpoint(),
        entity.getManagementUrl(),
        entity.getAdminCredentials(),
        entity.getAttributes());
  }
}
