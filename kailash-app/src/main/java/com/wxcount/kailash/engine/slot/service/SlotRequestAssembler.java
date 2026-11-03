/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.slot.pool.InstanceCatalogAdapter;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

final class SlotRequestAssembler {

  private final SpecModuleRegistry specModules;
  private final InstanceRepository instanceRepository;
  private final InstanceService instanceService;

  SlotRequestAssembler(
      SpecModuleRegistry specModules,
      InstanceRepository instanceRepository,
      InstanceService instanceService) {
    this.specModules = specModules;
    this.instanceRepository = instanceRepository;
    this.instanceService = instanceService;
  }

  ShellRequest shellRequestOf(SlotEntity slot) {
    return new ShellRequest(
        slot.getSlotId(),
        slot.getResourceName(),
        slotUsernameOf(slot),
        shellSpecOf(slot.getSpec()),
        handleOf(slot));
  }

  SeedRequest seedRequestOf(SlotEntity slot) {
    return new SeedRequest(
        slot.getSlotId(),
        slot.getResourceName(),
        slot.getCredentials(),
        slot.getEndpoint(),
        handleOf(slot));
  }

  SeedRequest seedRequestOf(SlotEntity slot, AcquireResult out, InstanceHandle instance) {
    return new SeedRequest(
        slot.getSlotId(), out.resourceName(), out.credentials(), slot.getEndpoint(), instance);
  }

  SeedPayload payloadOf(SlotSpec spec) {
    return specModuleOf(spec.category()).toSeedPayload(spec);
  }

  SeedPayload payloadOf(SlotEntity slot, SeedSpec requestSeed) {
    return specModuleOf(slot.getCategory()).toSeedPayload(slot.getSpec(), requestSeed);
  }

  void applyEndpoints(SlotEntity slot, AcquireResult out) {
    InstanceDescriptor bound = boundOf(slot);
    slot.setEndpoint(
        out.endpoint() != null ? out.endpoint() : bound != null ? bound.endpoint() : null);
    slot.setManagementUrl(
        out.managementUrl() != null
            ? out.managementUrl()
            : bound != null ? bound.managementUrl() : null);
  }

  Slot toSlot(SlotEntity entity) {
    InstanceDescriptor instance =
        entity.getInstanceName() == null
            ? null
            : instanceRepository
                .findByCategoryAndName(entity.getCategory(), entity.getInstanceName())
                .map(row -> descriptorOf(row, row.isHealthy()))
                .orElse(null);
    return new Slot(
        entity.getSlotId(),
        entity.getCategory(),
        entity.getResourceName(),
        entity.getEndpoint(),
        entity.getCredentials(),
        entity.getStatus(),
        entity.getManagementUrl(),
        entity.getChannelPrefix(),
        entity.getExpiresAt(),
        entity.getTenantId(),
        entity.getSite(),
        entity.isProvider(),
        instance);
  }

  private InstanceDescriptor boundOf(SlotEntity slot) {
    if (slot.getInstanceName() == null) {
      return null;
    }
    InstanceEntity instance =
        instanceService
            .findInstance(slot.getCategory(), slot.getInstanceName())
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "bound instance row missing for slot "
                            + slot.getSlotId()
                            + " (manually deleted from DB?): "
                            + slot.getInstanceName()));
    return descriptorOf(instance, true);
  }

  private InstanceHandle handleOf(SlotEntity slot) {
    if (slot.getInstanceName() == null) {
      return null;
    }
    return instanceRepository
        .findByCategoryAndName(slot.getCategory(), slot.getInstanceName())
        .map(InstanceCatalogAdapter::toHandle)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "bound instance row missing for slot "
                        + slot.getSlotId()
                        + " (manually deleted from DB?)"));
  }

  private ShellSpec shellSpecOf(SlotSpec spec) {
    if (spec == null) {
      return new ShellSpec(null, null, null, null, null, null);
    }
    return specModuleOf(spec.category()).toShellSpec(spec);
  }

  private SpecModule specModuleOf(String category) {
    return specModules
        .byCategory(category)
        .orElseThrow(
            () -> new IllegalStateException("no SpecModule registered for category: " + category));
  }

  private static String slotUsernameOf(SlotEntity slot) {
    return slot.getCredentials() == null ? null : slot.getCredentials().username();
  }

  private static InstanceDescriptor descriptorOf(InstanceEntity entity, boolean healthy) {
    return new InstanceDescriptor(
        entity.getName(),
        entity.getCategory(),
        entity.getVersion(),
        entity.getEndpoint(),
        entity.getManagementUrl(),
        healthy,
        0L,
        entity.getCapacity(),
        entity.getOrigin(),
        entity.getAgentId(),
        entity.getTenantId(),
        entity.getSite());
  }
}
