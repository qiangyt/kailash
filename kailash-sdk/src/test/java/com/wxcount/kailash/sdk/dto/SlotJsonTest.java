/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotJsonTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  @DisplayName(
      "legacy JSON without instance field deserializes with instance=null (old-client compat)")
  void deserializesLegacyJsonWithoutInstanceField() throws Exception {
    String json =
        "{\"slotId\":\"slot-1\",\"category\":\"demo\",\"resourceName\":\"r\","
            + "\"endpoint\":\"demo://in-memory\",\"credentials\":null,\"status\":\"ALLOCATED\","
            + "\"managementUrl\":null,\"expiresAt\":\"2026-09-01T00:00:00Z\"}";
    Slot slot = mapper.readValue(json, Slot.class);
    assertNull(slot.instance());

    assertNull(slot.tenantId());
    assertNull(slot.site());
    assertNull(slot.provider());
  }

  @Test
  @DisplayName("slot with instance descriptor round-trips (snapshot semantics carried on wire)")
  void serializesInstanceDescriptorRoundTrip() throws Exception {
    InstanceDescriptor instance =
        new InstanceDescriptor(
            "pg-1",
            "postgresql",
            "18",
            "jdbc:postgresql://db:5432/kailash",
            null,
            true,
            3,
            1,
            "LOCAL",
            null);
    Slot slot =
        new Slot(
            "slot-2",
            "postgresql",
            "kg_ab12",
            "jdbc:postgresql://db:5432/kailash",
            new SlotCredentials("kg_ab12", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            instance);

    Slot back = mapper.readValue(mapper.writeValueAsString(slot), Slot.class);
    assertEquals("pg-1", back.instance().name());
    assertEquals("postgresql", back.instance().category());
    assertEquals("18", back.instance().version());
    assertTrue(back.instance().healthy());
    assertEquals(3, back.instance().activeSlots());
    assertNull(back.instance().managementUrl());

    assertEquals("LOCAL", back.instance().origin());
    assertNull(back.instance().agentId());
  }
}
