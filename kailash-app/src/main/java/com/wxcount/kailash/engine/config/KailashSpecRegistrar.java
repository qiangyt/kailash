/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import com.wxcount.kailash.sdk.util.SdkVersions;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@Slf4j
public class KailashSpecRegistrar {

  @Bean
  JsonMapperBuilderCustomizer kailashSpecSubtypeRegistrar(SpecModuleRegistry specs) {
    return builder -> {
      for (SpecModule module : specs.data()) {
        builder.registerSubtypes(module.slotSpecType());
        if (module.seedSpecType() != null) {
          builder.registerSubtypes(module.seedSpecType());
        }
      }
    };
  }

  @Bean
  SmartInitializingSingleton kailashPluginReconciler(
      SpecModuleRegistry specs, SlotDriverRegistry drivers) {
    return () -> {
      reconcile(specs.data(), List.copyOf(drivers.all()));
      versionReconcile(drivers);

      conflictDetect(Thread.currentThread().getContextClassLoader());

      log.info(
          "[kailash] plugins loaded: drivers={}, specModules={}",
          drivers.all().stream().map(SlotDriver::categoryId).sorted().toList(),
          specs.data().stream()
              .map(m -> SpecModuleRegistry.typeName(m.slotSpecType()))
              .sorted()
              .toList());
    };
  }

  private static void versionReconcile(SlotDriverRegistry drivers) {
    versionReconcile(
        drivers,
        SdkVersions.currentSdkVersion(
            SlotSpec.class.getProtectionDomain().getCodeSource().getLocation()),
        PluginManifestReader::sdkVersionOf);
  }

  static void versionReconcile(
      SlotDriverRegistry drivers,
      Optional<String> engineSdkVersion,
      Function<Class<?>, Optional<String>> manifestReader) {
    if (engineSdkVersion.isEmpty()) {
      log.warn(
          "[kailash] kailash-sdk on engine classpath is not in jar form (exploded), skipping plugin version reconciliation");
      return;
    }
    String engineSdk = engineSdkVersion.get();
    int engineMajor = SdkVersions.majorOf(engineSdk);
    for (SlotDriver driver : drivers.all()) {
      Optional<String> pluginSdk = manifestReader.apply(driver.getClass());
      if (pluginSdk.isEmpty()) {
        log.warn(
            "[kailash] plugin {} jar is missing the Kailash-Sdk-Version manifest (exploded or legacy jar), skipping version reconciliation",
            driver.categoryId());
        continue;
      }
      if (SdkVersions.majorOf(pluginSdk.get()) != engineMajor) {
        throw configError(
            "plugin "
                + driver.categoryId()
                + " is compiled against sdk "
                + pluginSdk.get()
                + ", current engine sdk "
                + engineSdk
                + " has a different major version - incompatible");
      }
    }
  }

  static void conflictDetect(ClassLoader classLoader) {
    List<String> conflicts = ClasspathVersionConflictDetector.detect(classLoader);
    if (!conflicts.isEmpty()) {
      throw configError(
          "multiple versions of the same artifact on classpath:\n" + String.join("\n", conflicts));
    }
  }

  private static void reconcile(List<SpecModule> specModules, List<SlotDriver> drivers) {
    java.util.Set<String> specNames = new java.util.HashSet<>();
    for (SpecModule module : specModules) {
      String name = SpecModuleRegistry.typeName(module.slotSpecType());
      if (!specNames.add(name)) {
        throw configError(
            "kailash plugin category collision: category ["
                + name
                + "] is registered by multiple SpecModules");
      }
    }
    java.util.Set<String> driverNames = new java.util.HashSet<>();
    for (SlotDriver driver : drivers) {
      driverNames.add(driver.categoryId());
    }
    for (String name : driverNames) {
      if (!specNames.contains(name)) {
        throw configError(
            "kailash plugin contract incomplete: category ["
                + name
                + "] has a SlotDriver but no SpecModule registration");
      }
    }
    for (String name : specNames) {
      if (!driverNames.contains(name)) {
        log.warn(
            "[kailash] category [{}] registered spec only (driver not wired, possibly disabled by the enabled flag)",
            name);
      }
    }
  }

  private static InternalErrorException configError(String message) {
    return new InternalErrorException(SystemErrorCode.CONFIGURATION_ERROR, message);
  }
}
