/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SlotRecordTest {

  @Test
  void slot_recordComponents_resourceNameReplacesIndexName() {

    Slot slot =
        new Slot(
            "s1",
            "elasticsearch",
            "tenant_demo_kb",
            "http://localhost:19200",
            new SlotCredentials("elastic", "s3cret", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    assertEquals("s1", slot.slotId());
    assertEquals("elasticsearch", slot.category());
    assertEquals("tenant_demo_kb", slot.resourceName());
    assertEquals("http://localhost:19200", slot.endpoint());
    assertEquals("elastic", slot.credentials().username());
    assertEquals(SlotStatus.PROVISIONED, slot.status());
    assertNull(slot.channelPrefix());
  }

  @Test
  void slot_resourceNameForPostgresqlSchema() {
    Slot slot =
        new Slot(
            "s2",
            "postgresql",
            "tenant_demo_kb",
            "postgresql://localhost:5432/app",
            new SlotCredentials("app", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    assertEquals("tenant_demo_kb", slot.resourceName());
    assertEquals("postgresql", slot.category());
    assertEquals("app", slot.credentials().username());
  }

  @Test
  void slot_canonicalConstructor_carriesChannelPrefix() {

    Slot slot =
        new Slot(
            "s3",
            "redis",
            "3",
            "redis://localhost:16379",
            new SlotCredentials("default", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            "kg_ab12cd34",
            null,
            null);
    assertEquals("kg_ab12cd34", slot.channelPrefix());
    assertEquals("redis", slot.category());
  }

  @Test
  void slot_channelPrefixNullForNonRedisCategories() {

    Slot slot =
        new Slot(
            "s4",
            "postgresql",
            "tenant_demo_kb",
            "postgresql://localhost:5432/app",
            new SlotCredentials("app", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null);
    assertNull(slot.channelPrefix());
  }
}
