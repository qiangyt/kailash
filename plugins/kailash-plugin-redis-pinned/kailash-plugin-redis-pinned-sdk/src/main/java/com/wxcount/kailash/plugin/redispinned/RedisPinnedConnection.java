/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ConnectionUrls;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@JsonTypeName("redis-pinned")
public class RedisPinnedConnection extends ResourceConnection {

  @Schema(
      description =
          "The pinned db index (the resource name) - view-only routing information; the proxy "
              + "pins the db server-side and rejects SELECT, so the redis URL key carries no /db "
              + "segment.")
  private final Integer db;

  public RedisPinnedConnection(@JsonProperty("db") Integer db) {
    super(null, null, null);
    this.db = db;
  }

  public RedisPinnedConnection(String scheme, String host, Integer port, Integer db) {
    super(scheme, host, port);
    this.db = db;
  }

  @Override
  public String category() {
    return "redis-pinned";
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    boolean userPass = credentials != null && credentials.username() != null;
    String user = userPass ? credentials.username() : null;
    String password = userPass ? credentials.password() : null;
    String redis = scheme() + "://" + ConnectionUrls.hostPort(host(), port());

    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("redis", redis);
    if (userPass) {
      urls.put("redisAuth", ConnectionUrls.withUserinfo(redis, user, password));
    }
    return urls;
  }

  @JsonProperty("db")
  public Integer db() {
    return db;
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof RedisPinnedConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(db, other.db);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), db);
  }
}
