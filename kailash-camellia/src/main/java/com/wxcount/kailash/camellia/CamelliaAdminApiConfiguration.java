/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.camellia;

import com.netease.nim.camellia.redis.proxy.admin.AdminApiServer;
import com.netease.nim.camellia.redis.proxy.admin.AdminRouteConfProvider;
import com.netease.nim.camellia.redis.proxy.admin.RouteStore;
import com.netease.nim.camellia.redis.proxy.springboot.CamelliaRedisProxyProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class CamelliaAdminApiConfiguration {

  @Bean
  RouteStore routeStore(CamelliaRedisProxyProperties properties) throws IOException {
    Path dir = Path.of(requireConfig(properties, "admin.route.store.dir"));
    Files.createDirectories(dir);
    return new RouteStore(dir);
  }

  @Bean
  AdminRouteConfProvider adminRouteConfProvider(RouteStore routeStore) {
    return new AdminRouteConfProvider(routeStore);
  }

  @Bean(initMethod = "start", destroyMethod = "stop")
  AdminApiServer adminApiServer(
      CamelliaRedisProxyProperties properties,
      RouteStore routeStore,
      AdminRouteConfProvider provider) {
    int port = parsePort(properties);
    String apiKey = requireConfig(properties, "admin.api.key");
    return new AdminApiServer(port, apiKey, routeStore, provider);
  }

  private static String requireConfig(CamelliaRedisProxyProperties properties, String key) {
    String value = properties.getConfig().get(key);
    if (value == null || value.isBlank()) {
      throw camelliaConfigError(
          "camellia-redis-proxy.config." + key + " is required for the admin API assembly");
    }
    return value.trim();
  }

  private static int parsePort(CamelliaRedisProxyProperties properties) {
    String raw = requireConfig(properties, "admin.port");
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException e) {
      throw camelliaConfigError(
          "camellia-redis-proxy.config.admin.port is not a decimal integer: " + raw, e);
    }
  }

  private static IllegalStateException camelliaConfigError(String message) {
    return new IllegalStateException(message);
  }

  private static IllegalStateException camelliaConfigError(String message, Throwable cause) {
    return new IllegalStateException(message, cause);
  }
}
