/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ConnectionUrls;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@JsonTypeName("redis-ns")
public class RedisNsConnection extends ResourceConnection {

  public RedisNsConnection() {
    super(null, null, null);
  }

  public RedisNsConnection(String scheme, String host, Integer port) {
    super(scheme, host, port);
  }

  @Override
  public String category() {
    return "redis-ns";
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

  @Override
  public boolean equals(Object o) {
    return o instanceof RedisNsConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port());
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port());
  }
}
