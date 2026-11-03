/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.SlotCredentials;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AcquireResultTest {

  @Test
  void fourArgConvenienceConstructor_allComponents() {
    SlotCredentials creds = new SlotCredentials("user", "pass", null);
    AcquireResult result =
        new AcquireResult(creds, "kg_ab12", "http://es:9200", "http://mgmt:9200");
    assertEquals(creds, result.credentials());
    assertEquals("kg_ab12", result.resourceName());
    assertEquals("http://es:9200", result.endpoint());
    assertEquals("http://mgmt:9200", result.managementUrl());

    assertNull(result.channelPrefix());
  }

  @Test
  void canonicalConstructor_carriesChannelPrefix() {

    AcquireResult result =
        new AcquireResult(
            new SlotCredentials("default", "pass", null), "3", null, null, "kg_ab12cd34");
    assertEquals("kg_ab12cd34", result.channelPrefix());
    assertEquals("3", result.resourceName());
    assertEquals("default", result.credentials().username());
  }

  @Test
  void canonicalConstructor_channelPrefixNullable() {

    AcquireResult result =
        new AcquireResult(new SlotCredentials("elastic", "pw", null), "kg-x", null, null, null);
    assertNull(result.channelPrefix());
  }

  @Test
  void twoArgConstructor_endpointsNull() {
    SlotCredentials creds = new SlotCredentials("user", "pass", null);
    AcquireResult result = new AcquireResult(creds, "kg_ab12");
    assertEquals(creds, result.credentials());
    assertEquals("kg_ab12", result.resourceName());
    assertNull(result.endpoint());
    assertNull(result.managementUrl());

    assertNull(result.channelPrefix());
  }

  @Test
  void nullCredentials_allowed() {
    AcquireResult result = new AcquireResult(null, "db0");
    assertNull(result.credentials());
    assertEquals("db0", result.resourceName());
  }

  @Test
  void equality_sameValues() {
    AcquireResult a = new AcquireResult(null, "db0");
    AcquireResult b = new AcquireResult(null, "db0");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
