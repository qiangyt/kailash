/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InstanceCatalogAdapterTest {

  private static final String CATEGORY = "postgresql";
  private static final String ENDPOINT = "jdbc:postgresql://pg-a:15432/kailash";
  private static final String MANAGEMENT_URL = "http://pg-a:18888/api";
  private static final SlotCredentials ADMIN = new SlotCredentials("admin", "adminpw", null);
  private static final Map<String, String> ATTRIBUTES = Map.of("meta", "pg-a");

  private InstanceRepository store;
  private InstanceCatalogAdapter catalog;

  @BeforeEach
  void setUp() {
    store = LoopbackRepositories.instanceRepository();
    catalog = new InstanceCatalogAdapter(store);
  }

  @Test
  @DisplayName("require hit: assembles full InstanceHandle (7 fields) from the row")
  void requireHitAssemblesFullHandle() {
    store.save(row(CATEGORY, "pg-a"));

    InstanceHandle handle = catalog.require(CATEGORY, "pg-a");

    assertThat(handle.name()).isEqualTo("pg-a");
    assertThat(handle.category()).isEqualTo(CATEGORY);
    assertThat(handle.version()).isEqualTo("8.4");
    assertThat(handle.endpoint()).isEqualTo(ENDPOINT);
    assertThat(handle.managementUrl()).isEqualTo(MANAGEMENT_URL);
    assertThat(handle.adminCredentials()).isEqualTo(ADMIN);
    assertThat(handle.attributes()).isEqualTo(ATTRIBUTES);
  }

  @Test
  @DisplayName("require miss: IllegalStateException carrying 'instance not registered'")
  void requireUnknownThrows() {
    assertThatThrownBy(() -> catalog.require(CATEGORY, "ghost"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("instance not registered");
  }

  @Test
  @DisplayName("find: hit -> Optional of assembled handle; miss -> empty")
  void findHitAndMiss() {
    store.save(row(CATEGORY, "pg-a"));

    assertThat(catalog.find(CATEGORY, "pg-a"))
        .hasValueSatisfying(
            handle -> {
              assertThat(handle.name()).isEqualTo("pg-a");
              assertThat(handle.endpoint()).isEqualTo(ENDPOINT);
            });

    assertThat(catalog.find(CATEGORY, "ghost")).isEmpty();
    assertThat(catalog.find("redis", "pg-a")).isEmpty();
  }

  @Test
  @DisplayName("list: filters by category and sorts by name ascending; unknown -> empty")
  void listFiltersByCategoryAndSortsByName() {

    store.save(row(CATEGORY, "pg-c"));
    store.save(row(CATEGORY, "pg-a"));
    store.save(row("redis", "rd-1"));
    store.save(row(CATEGORY, "pg-b"));

    assertThat(catalog.list(CATEGORY))
        .extracting(InstanceHandle::name)
        .containsExactly("pg-a", "pg-b", "pg-c");

    assertThat(catalog.list("ghost")).isEmpty();
  }

  private static InstanceEntity row(String category, String name) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(category);
    entity.setName(name);
    entity.setVersion("8.4");
    entity.setEndpoint(ENDPOINT);
    entity.setManagementUrl(MANAGEMENT_URL);
    entity.setAdminCredentials(ADMIN);
    entity.setAttributes(ATTRIBUTES);
    entity.setRegisteredAt(Instant.now());
    entity.setCapacity(10);
    return entity;
  }
}
