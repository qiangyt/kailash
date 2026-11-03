/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import java.time.Duration;

public interface TransientCdpClient extends AutoCloseable {

  static TransientCdpClient open(String chromeHttpBase) {
    return WsTransientCdpClient.open(chromeHttpBase);
  }

  static TransientCdpClient open(
      String chromeHttpBase, Duration connectTimeout, Duration responseTimeout) {
    return WsTransientCdpClient.open(chromeHttpBase, connectTimeout, responseTimeout);
  }

  <T> T send(String method, Object params, Class<T> resultType);

  @Override
  void close();

  final class CdpCommandException extends RuntimeException {

    public CdpCommandException(String method, String chromeMessage) {
      super("CDP command " + method + " failed: " + chromeMessage);
    }
  }
}
