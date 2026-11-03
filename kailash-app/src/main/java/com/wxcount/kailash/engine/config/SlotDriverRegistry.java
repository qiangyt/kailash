/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class SlotDriverRegistry {

  private final Map<String, SlotDriver> drivers = new ConcurrentHashMap<>();

  public SlotDriverRegistry(List<SlotDriver> driverBeans) {
    for (SlotDriver driver : driverBeans) {
      SlotDriver prev = drivers.putIfAbsent(driver.categoryId(), driver);
      if (prev != null) {
        throw new InternalErrorException(
            SystemErrorCode.CONFIGURATION_ERROR,
            "kailash plugin category collision: category ["
                + driver.categoryId()
                + "] is registered by two driver implementations: "
                + prev.getClass().getName()
                + " and "
                + driver.getClass().getName()
                + " - check for duplicate plugin jars under /plugins");
      }
    }
  }

  public SlotDriver get(String category) {
    SlotDriver driver = drivers.get(category);
    if (driver == null) {
      throw new BadRequestException(SlotErrorCode.UNKNOWN_CATEGORY);
    }
    return driver;
  }

  public Optional<SlotDriver> tryGet(String category) {
    return Optional.ofNullable(drivers.get(category));
  }

  public Collection<SlotDriver> all() {
    return List.copyOf(drivers.values());
  }

  public Set<String> categories() {
    return Set.copyOf(drivers.keySet());
  }
}
