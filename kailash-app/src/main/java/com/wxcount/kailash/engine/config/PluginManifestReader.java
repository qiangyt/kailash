/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.JarFile;

public final class PluginManifestReader {

  private PluginManifestReader() {}

  public static Optional<String> sdkVersionOf(Class<?> driverClass) {
    try {
      Path jar = Path.of(driverClass.getProtectionDomain().getCodeSource().getLocation().toURI());
      return readSdkVersionFromJar(jar);
    } catch (URISyntaxException | RuntimeException e) {

      return Optional.empty();
    }
  }

  public static Optional<String> readSdkVersionFromJar(Path jarPath) {
    try (JarFile jf = new JarFile(jarPath.toFile())) {
      return Optional.ofNullable(jf.getManifest())
          .map(m -> m.getMainAttributes().getValue("Kailash-Sdk-Version"));
    } catch (IOException | RuntimeException e) {

      return Optional.empty();
    }
  }
}
