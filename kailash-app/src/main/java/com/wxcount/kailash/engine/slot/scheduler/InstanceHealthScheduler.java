/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.kailash.engine.slot.InstancePoolProperties;
import com.wxcount.kailash.engine.slot.facade.InstanceFacade;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

@Slf4j
public class InstanceHealthScheduler implements SchedulingConfigurer {

  private final InstanceFacade instanceFacade;
  private final InstancePoolProperties properties;

  public InstanceHealthScheduler(InstanceFacade instanceFacade, InstancePoolProperties properties) {
    this.instanceFacade = instanceFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::sweepOnce, properties.getProbeInterval());
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    sweepOnce();
  }

  void sweepOnce() {
    try {
      instanceFacade.probeCycle();
    } catch (Exception e) {
      log.error("[instance-pool] probe round failed unexpectedly", e);
    }
  }
}
