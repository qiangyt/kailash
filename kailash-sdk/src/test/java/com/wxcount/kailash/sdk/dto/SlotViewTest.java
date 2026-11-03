/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SlotViewTest {

  private final ObjectMapper mapper = new ObjectMapper();

  private static final Instant EXPIRES = Instant.parse("2026-09-10T14:00:00Z");
  private static final Instant CREATED = Instant.parse("2026-09-10T10:00:00Z");

  private SlotView fullView() {
    return new SlotView(
        "slot-1",
        "elasticsearch",
        "kg_ab12",
        "http://es:9200",
        new SlotCredentials("elastic", "s3cret", null),
        SlotStatus.PROVISIONED,
        null,
        EXPIRES,
        "alice",
        "Alice",
        "tangka-it",
        "run-42",
        CREATED);
  }

  @Test
  void recordComponents() {
    SlotView v = fullView();
    assertEquals("slot-1", v.slotId());
    assertEquals("elasticsearch", v.category());
    assertEquals("kg_ab12", v.resourceName());
    assertEquals("http://es:9200", v.endpoint());
    assertEquals("elastic", v.credentials().username());
    assertEquals(SlotStatus.PROVISIONED, v.status());
    assertNull(v.managementUrl());
    assertEquals(EXPIRES, v.expiresAt());
    assertEquals("alice", v.ownerUsername());
    assertEquals("Alice", v.ownerNickName());
    assertEquals("tangka-it", v.callerApp());
    assertEquals("run-42", v.callerRun());
    assertEquals(CREATED, v.createdAt());

    assertNull(v.channelPrefix());
  }

  @Test
  void serializationRoundTrip() throws Exception {
    SlotView original = fullView();
    String json = mapper.writeValueAsString(original);
    SlotView back = mapper.readValue(json, SlotView.class);
    assertEquals(original.slotId(), back.slotId());
    assertEquals(original.category(), back.category());
    assertEquals(original.resourceName(), back.resourceName());
    assertEquals(original.endpoint(), back.endpoint());
    assertEquals(original.credentials().username(), back.credentials().username());
    assertEquals(original.status(), back.status());
    assertEquals(original.expiresAt(), back.expiresAt());
    assertEquals(original.ownerUsername(), back.ownerUsername());
    assertEquals(original.ownerNickName(), back.ownerNickName());
    assertEquals(original.callerApp(), back.callerApp());
    assertEquals(original.callerRun(), back.callerRun());
    assertEquals(original.createdAt(), back.createdAt());
  }

  @Test
  void channelPrefixSerializationRoundTrip() throws Exception {

    SlotView original =
        new SlotView(
            "slot-redis",
            "redis",
            "3",
            "redis://h:6379",
            new SlotCredentials("default", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            "kg_ab12cd34",
            EXPIRES,
            "alice",
            "Alice",
            "tangka-it",
            "run-42",
            CREATED);
    String json = mapper.writeValueAsString(original);
    SlotView back = mapper.readValue(json, SlotView.class);
    assertEquals("kg_ab12cd34", back.channelPrefix());
  }

  @Test
  void nullOwnerFields_displayAsDash() {

    SlotView v =
        new SlotView(
            "s2",
            "redis",
            "db0",
            "redis://h:6379",
            null,
            SlotStatus.ALLOCATED,
            null,
            null,
            null,
            null,
            null,
            null,
            CREATED);
    assertNull(v.ownerUsername());
    assertNull(v.ownerNickName());
    assertNull(v.callerApp());
    assertNull(v.callerRun());
    assertNull(v.credentials());
    assertNull(v.expiresAt());
    assertNull(v.channelPrefix());
  }

  @Test
  void equality_sameValues() {
    SlotView a = fullView();
    SlotView b = fullView();
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
