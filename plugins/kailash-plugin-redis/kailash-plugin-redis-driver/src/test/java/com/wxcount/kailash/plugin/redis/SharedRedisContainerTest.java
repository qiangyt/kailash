/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.plugin.redis.driver.SharedRedisContainer;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import java.lang.reflect.Field;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;

import static org.assertj.core.api.Assertions.assertThat;

class SharedRedisContainerTest {

  @Test
  void getInstance_shouldReturnSameInstance() {
    SharedRedisContainer instance1 = SharedRedisContainer.getInstance();
    SharedRedisContainer instance2 = SharedRedisContainer.getInstance();
    assertThat(instance1).isSameAs(instance2);
  }

  @Test
  void getRedisUrl_shouldStartWithRedisProtocol() {
    SharedRedisContainer container = SharedRedisContainer.getInstance();
    container.start();
    String url = container.getRedisUrl();
    assertThat(url).startsWith("redis://");
  }

  @Test
  void password_isNonEmptyStableAndUrlSafe() {
    SharedRedisContainer container = SharedRedisContainer.getInstance();
    String first = container.getPassword();
    assertThat(first).isNotEmpty().hasSize(32).matches("[A-Za-z0-9-_]+");

    assertThat(container.getPassword()).isEqualTo(first);
  }

  @Test
  @SuppressWarnings("PMD.AvoidAccessibilityChange")
  void start_isIdempotent() throws Exception {
    SharedRedisContainer container = SharedRedisContainer.getInstance();

    container.start();

    container.start();

    container.start();

    Field containerField = SharedRedisContainer.class.getDeclaredField("container");
    containerField.setAccessible(true);
    GenericContainer<?> redisContainer = (GenericContainer<?>) containerField.get(container);
    assertThat(redisContainer.isRunning()).isTrue();
  }

  @Test
  @SuppressWarnings("PMD.AvoidAccessibilityChange")
  void getRedisUrl_usesContainerHostNotLocalhostLiteral() throws Exception {
    SharedRedisContainer shared = SharedRedisContainer.getInstance();
    shared.start();

    Field containerField = SharedRedisContainer.class.getDeclaredField("container");
    containerField.setAccessible(true);
    GenericContainer<?> redisContainer = (GenericContainer<?>) containerField.get(shared);
    String actualHost = redisContainer.getHost();
    int port = redisContainer.getMappedPort(SharedRedisContainer.REDIS_PORT);

    String url = shared.getRedisUrl();

    assertThat(url).isEqualTo("redis://:" + shared.getPassword() + "@" + actualHost + ":" + port);
  }

  @Test
  @SuppressWarnings("PMD.AvoidAccessibilityChange")
  void adminJedis_authenticatesWithUsernameAndPassword() throws Exception {
    SharedRedisContainer shared = SharedRedisContainer.getInstance();

    try (redis.clients.jedis.Jedis admin = new redis.clients.jedis.Jedis(shared.getRedisUrl())) {
      admin.aclSetUser(
          "kailash_ops",
          "reset",
          "on",
          ">ops-ut-pass",
          "~*",
          "&*",
          "+@all",
          "-flushall",
          "-config",
          "-module",
          "-debug",
          "-shutdown",
          "-script");
    }

    String endpoint = "redis://" + shared.getHost() + ":" + shared.getPort() + "/";
    InstanceHandle opsHandle =
        new InstanceHandle(
            "ut-ops-instance",
            "redis",
            "8",
            endpoint,
            null,
            new com.wxcount.kailash.sdk.dto.SlotCredentials("kailash_ops", "ops-ut-pass", null),
            null);
    var method =
        Class.forName("com.wxcount.kailash.plugin.redis.driver.RedisSlotDriver")
            .getDeclaredMethod("adminJedis", InstanceHandle.class);
    method.setAccessible(true);
    try (redis.clients.jedis.Jedis opsConn =
        (redis.clients.jedis.Jedis) method.invoke(null, opsHandle)) {
      assertThat(opsConn.ping()).isEqualTo("PONG");
    }
  }
}
