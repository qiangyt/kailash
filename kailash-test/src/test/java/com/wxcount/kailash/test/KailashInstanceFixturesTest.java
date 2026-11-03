/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.web.util.DefaultUriBuilderFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KailashInstanceFixturesTest {

  private HttpServer server;
  private TestRestTemplate rest;
  private volatile int status;
  private volatile String body;

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    rest = new TestRestTemplate();
    rest.getRestTemplate()
        .setUriTemplateHandler(
            new DefaultUriBuilderFactory("http://127.0.0.1:" + server.getAddress().getPort()));
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void register_errorBody_surfacesStatusAndRawBody() {
    status = 400;
    body =
        "{\"timestamp\":\"2026-09-15T00:22:07Z\",\"errorCode\":\"SLOT-1012\",\"httpStatus\":400,"
            + "\"message\":\"instance chrome/it-chrome probe failed: /json/version probe failed: "
            + "java.net.http.HttpTimeoutException: request timed out\"}";
    assertThatThrownBy(
            () -> KailashInstanceFixtures.register(rest, "chrome", "it-chrome", stubRegistration()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("400 BAD_REQUEST")
        .hasMessageContaining("SLOT-1012")
        .hasMessageContaining("request timed out");
  }

  @Test
  void register_success_parsesDescriptor() {
    status = 200;
    body =
        "{\"name\":\"it-chrome\",\"category\":\"chrome\",\"version\":null,"
            + "\"endpoint\":\"http://127.0.0.1:9222\",\"managementUrl\":null,"
            + "\"healthy\":true,\"activeSlots\":0,\"capacity\":7}";
    InstanceDescriptor descriptor =
        KailashInstanceFixtures.register(rest, "chrome", "it-chrome", stubRegistration());
    assertThat(descriptor.name()).isEqualTo("it-chrome");
    assertThat(descriptor.endpoint()).isEqualTo("http://127.0.0.1:9222");
    assertThat(descriptor.healthy()).isTrue();
    assertThat(descriptor.activeSlots()).isZero();
    assertThat(descriptor.capacity()).isEqualTo(7);
  }

  @Test
  void register_successGarbledBody_failsFastWithRawBody() {
    status = 200;
    body = "<html>not json</html>";
    assertThatThrownBy(
            () -> KailashInstanceFixtures.register(rest, "chrome", "it-chrome", stubRegistration()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("200 OK")
        .hasMessageContaining("<html>not json</html>");
  }

  private static InstanceRegistration stubRegistration() {
    return KailashInstanceFixtures.registration(null, "http://127.0.0.1:9222", null, 7);
  }
}
