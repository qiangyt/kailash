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
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CamelliaAdminApiConfigurationTest {

  private static final String API_KEY = "ut-admin-api-key";

  private final CamelliaAdminApiConfiguration config = new CamelliaAdminApiConfiguration();

  private static CamelliaRedisProxyProperties properties(Map<String, String> configMap) {
    CamelliaRedisProxyProperties properties = new CamelliaRedisProxyProperties();
    properties.setConfig(new HashMap<>(configMap));
    return properties;
  }

  private static Map<String, String> validConfig(Path storeDir) {
    Map<String, String> map = new HashMap<>();
    map.put("admin.port", "18081");
    map.put("admin.api.key", API_KEY);
    map.put("admin.route.store.dir", storeDir.toString());
    return map;
  }

  @Test
  void routeStoreCreatesMissingDirectory(@TempDir Path base) throws IOException {
    Path storeDir = base.resolve("nested/routes");

    RouteStore store = config.routeStore(properties(validConfig(storeDir)));

    assertThat(store).isNotNull();
    assertThat(storeDir).isDirectory();
  }

  @Test
  void routeStoreFailsFastOnMissingStoreDirKey(@TempDir Path base) {
    Map<String, String> map = validConfig(base);
    map.remove("admin.route.store.dir");

    assertThatThrownBy(() -> config.routeStore(properties(map)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("admin.route.store.dir");
  }

  @Test
  void adminRouteConfProviderLoadsPersistedRoutes(@TempDir Path base) throws IOException {

    RouteStore store = config.routeStore(properties(validConfig(base)));
    store.save(
        "slot-ut-1",
        new RouteStore.StoredRoute("redis://127.0.0.1:6379", 3, "slot-ut-1", "p", "helper", "h"));

    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);

    assertThat(provider).isNotNull();
    assertThat(store.get("slot-ut-1")).isNotNull();
  }

  @Test
  void adminApiServerFailsFastOnMissingPortKey(@TempDir Path base) throws IOException {
    RouteStore store = config.routeStore(properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.remove("admin.port");

    assertThatThrownBy(() -> config.adminApiServer(properties(map), store, provider))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("admin.port");
  }

  @Test
  void adminApiServerFailsFastOnNonIntegerPort(@TempDir Path base) throws IOException {
    RouteStore store = config.routeStore(properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.put("admin.port", "not-a-port");

    assertThatThrownBy(() -> config.adminApiServer(properties(map), store, provider))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("not-a-port");
  }

  @Test
  void adminApiServerFailsFastOnBlankApiKey(@TempDir Path base) throws IOException {
    RouteStore store = config.routeStore(properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    map.put("admin.api.key", "  ");

    assertThatThrownBy(() -> config.adminApiServer(properties(map), store, provider))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("admin.api.key");
  }

  @Test
  void adminApiServerServesAuthenticatedRouteList(@TempDir Path base) throws Exception {
    RouteStore store = config.routeStore(properties(validConfig(base)));
    AdminRouteConfProvider provider = config.adminRouteConfProvider(store);
    Map<String, String> map = validConfig(base);
    int port = reserveEphemeralPort();
    map.put("admin.port", String.valueOf(port));

    AdminApiServer server = config.adminApiServer(properties(map), store, provider);
    try {
      server.start();

      HttpResponse<String> unauthorized = httpGet(port, "wrong-key");
      assertThat(unauthorized.statusCode()).isEqualTo(401);
      HttpResponse<String> authorized = httpGet(port, API_KEY);
      assertThat(authorized.statusCode()).isEqualTo(200);
      assertThat(authorized.body()).isEqualTo("[]");
    } finally {
      assertThatCode(server::stop).doesNotThrowAnyException();
    }
  }

  private static int reserveEphemeralPort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  private static HttpResponse<String> httpGet(int port, String apiKey) throws Exception {
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin/routes"))
            .timeout(Duration.ofSeconds(5))
            .header("X-Admin-API-Key", apiKey)
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }
}
