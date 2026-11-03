/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.kailash.sdk.dto.InstanceHealth;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

public final class InstanceTcpProbe {

  private InstanceTcpProbe() {}

  public static InstanceHealth probe(String endpoint, int timeoutMs) {
    String hostPort = parseHostPort(endpoint);
    int colonIdx = hostPort.lastIndexOf(':');
    if (colonIdx < 0) {
      throw new IllegalArgumentException(
          "endpoint has no host:port to probe (parse result: \"" + hostPort + "\"): " + endpoint);
    }
    String host = hostPort.substring(0, colonIdx);
    String portSegment = hostPort.substring(colonIdx + 1);
    final int port;
    try {
      port = Integer.parseInt(portSegment);
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException(
          "endpoint port is not numeric (parse result: \"" + hostPort + "\"): " + endpoint, e);
    }
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(host, port), timeoutMs);
      return InstanceHealth.up("tcp " + hostPort + " reachable");
    } catch (IOException e) {
      return InstanceHealth.down("tcp " + hostPort + " unreachable: " + e.getMessage());
    }
  }

  public static String parseHostPort(String endpoint) {
    String s = endpoint;
    int schemeIdx = s.indexOf("://");
    if (schemeIdx >= 0) {
      s = s.substring(schemeIdx + 3);
    }
    int atIdx = s.lastIndexOf('@');
    if (atIdx >= 0) {
      s = s.substring(atIdx + 1);
    }
    int slashIdx = s.indexOf('/');
    if (slashIdx >= 0) {
      s = s.substring(0, slashIdx);
    }
    return s;
  }
}
