/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

public final class KailashInstanceFixtures {

  private static final Logger LOG = LoggerFactory.getLogger(KailashInstanceFixtures.class);

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private KailashInstanceFixtures() {}

  public static InstanceDescriptor register(
      TestRestTemplate rootRest, String category, String name, InstanceRegistration reg) {

    ResponseEntity<String> resp =
        rootRest.exchange(
            "/api/categories/" + category + "/instances/" + name,
            HttpMethod.PUT,
            new HttpEntity<>(reg),
            String.class);
    if (!resp.getStatusCode().is2xxSuccessful()
        || resp.getBody() == null
        || resp.getBody().isBlank()) {
      throw new AssertionError(
          "[kailash-test] register instance failed: "
              + category
              + "/"
              + name
              + " → "
              + resp.getStatusCode()
              + " "
              + resp.getBody());
    }
    try {
      return MAPPER.readValue(resp.getBody(), InstanceDescriptor.class);
    } catch (JacksonException e) {
      throw new AssertionError(
          "[kailash-test] register instance response unparseable: "
              + category
              + "/"
              + name
              + " → "
              + resp.getStatusCode()
              + " "
              + resp.getBody(),
          e);
    }
  }

  public static void deregister(TestRestTemplate rest, String category, String name) {
    ResponseEntity<Void> resp =
        rest.exchange(
            "/api/categories/" + category + "/instances/" + name,
            HttpMethod.DELETE,
            HttpEntity.EMPTY,
            Void.class);
    if (resp.getStatusCode().value() == 404 || resp.getStatusCode().value() == 409) {
      LOG.warn(
          "[kailash-test] deregister tolerated {} (teardown semantics: 404=not registered / 409=active slot): {}/{}",
          resp.getStatusCode(),
          category,
          name);
      return;
    }
    if (!resp.getStatusCode().is2xxSuccessful()) {
      throw new AssertionError(
          "[kailash-test] deregister instance failed: "
              + category
              + "/"
              + name
              + " → "
              + resp.getStatusCode());
    }
  }

  public static void markAgentInstance(
      JdbcTemplate metaJdbc, String category, String name, String agentId) {
    int updated =
        metaJdbc.update(
            "UPDATE ka_instance SET origin = 'AGENT', agent_id = ?,"
                + " admin_username = NULL, admin_password = NULL, admin_token = NULL"
                + " WHERE category = ? AND name = ?",
            agentId,
            category,
            name);
    if (updated != 1) {
      throw new AssertionError(
          "[kailash-test] markAgentInstance affected "
              + updated
              + " rows (expected 1) — instance not registered? "
              + category
              + "/"
              + name);
    }
  }

  public static InstanceRegistration registration(
      String version, String endpoint, SlotCredentials adminCredentials, int capacity) {
    return new InstanceRegistration(version, endpoint, null, adminCredentials, capacity, null);
  }
}
