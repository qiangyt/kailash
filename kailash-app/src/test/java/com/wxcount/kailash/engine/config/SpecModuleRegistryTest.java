/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpecModuleRegistryTest {

  public static class FakeSpecModule implements SpecModule {
    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return FakeSpec.class;
    }

    @Override
    public String description() {
      return "Test fake module (fake-cat): for ServiceLoader discovery verification, no real resource semantics.";
    }

    @Override
    public String usage() {
      return "Only for SpecModuleRegistry discovery/reconciliation UTs; cannot be acquired.";
    }
  }

  @JsonTypeName("fake-cat")
  static class FakeSpec extends SlotSpec {
    @Override
    public String category() {
      return "fake-cat";
    }

    @Override
    public String resourceName(String slotId) {
      return "fake-" + slotId;
    }
  }

  @Test
  void serviceLoaderDiscoveryWorks() {
    SpecModuleRegistry registry = new SpecModuleRegistry();
    assertThat(registry.data())
        .extracting(m -> SpecModuleRegistry.typeName(m.slotSpecType()))
        .contains("fake-cat");
    assertThat(registry.byCategory("fake-cat")).isPresent();
    assertThat(registry.byCategory("no-such")).isEmpty();
  }

  @Test
  void givenModulesSeam() {
    SpecModuleRegistry viaList = new SpecModuleRegistry(List.of(new FakeSpecModule()));
    assertThat(viaList.data()).hasSize(1);
  }
}
