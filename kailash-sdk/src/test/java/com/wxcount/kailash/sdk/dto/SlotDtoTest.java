/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SlotDtoTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void slot_recordComponents() {
    Slot slot =
        new Slot(
            "s1",
            "elasticsearch",
            "tenant_demo_knowledge",
            "http://localhost:19200",
            new SlotCredentials("elastic", "s3cret", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    assertEquals("s1", slot.slotId());
    assertEquals("elasticsearch", slot.category());
    assertEquals("tenant_demo_knowledge", slot.resourceName());
    assertEquals("http://localhost:19200", slot.endpoint());
    assertEquals("elastic", slot.credentials().username());
    assertEquals(SlotStatus.PROVISIONED, slot.status());
  }

  @Test
  void slot_withCredentials_serializationRoundTrip() throws Exception {
    Slot slot =
        new Slot(
            "id1",
            "hatchet",
            "707d0855-x",
            "hatchet:7077",
            new SlotCredentials(null, null, "eyJabc"),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    String json = mapper.writeValueAsString(slot);
    Slot back = mapper.readValue(json, Slot.class);
    assertEquals("eyJabc", back.credentials().token());
  }

  @Test
  void slot_withManagementUrl_serializationRoundTrip() throws Exception {

    Slot slot =
        new Slot(
            "id-hatchet",
            "hatchet",
            "707d0855-x",
            "localhost:32770",
            new SlotCredentials(null, null, "eyJabc"),
            SlotStatus.ALLOCATED,
            "http://localhost:32771",
            java.time.Instant.parse("2026-08-31T12:00:00Z"),
            null);
    String json = mapper.writeValueAsString(slot);
    Slot back = mapper.readValue(json, Slot.class);
    assertEquals("http://localhost:32771", back.managementUrl());
    assertEquals("localhost:32770", back.endpoint());
    assertEquals(java.time.Instant.parse("2026-08-31T12:00:00Z"), back.expiresAt());
  }

  @Test
  void slot_jsonMissingManagementUrlField_deserializesToNull() throws Exception {

    String json =
        """
        {"slotId":"id-old","category":"hatchet","resourceName":"707d0855-x",\
        "endpoint":"hatchet:7077",\
        "credentials":{"username":null,"password":null,"token":"eyJabc"},\
        "status":"ALLOCATED"}
        """;
    Slot back = mapper.readValue(json, Slot.class);
    assertNull(back.managementUrl());
    assertEquals("hatchet", back.category());
  }

  @Test
  void snapshot_recordComponents() {
    Snapshot snapshot =
        new Snapshot("snap1", "s1", java.time.Instant.parse("2026-08-05T00:00:00Z"), true);
    assertEquals("snap1", snapshot.snapshotId());
    assertEquals("s1", snapshot.slotId());
    assertEquals("2026-08-05T00:00:00Z", snapshot.createdAt().toString());
  }
}
