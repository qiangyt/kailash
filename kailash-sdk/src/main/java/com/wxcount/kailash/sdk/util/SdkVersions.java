/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.util;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class SdkVersions {

  private static final String POM_PROPERTIES =
      "META-INF/maven/com.wxcount/kailash-sdk/pom.properties";

  private SdkVersions() {}

  public static Optional<String> currentSdkVersion(ClassLoader loader) {
    if (loader == null) {
      return Optional.empty();
    }
    try {
      URL resource = loader.getResource(POM_PROPERTIES);
      if (resource == null) {
        return Optional.empty();
      }
      Properties props = new Properties();
      try (InputStream in = resource.openStream()) {
        props.load(in);
      }
      return Optional.ofNullable(props.getProperty("version"));
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  public static Optional<String> currentSdkVersion(URL codeSourceLocation) {
    try {
      Path path = Path.of(codeSourceLocation.toURI());
      if (!Files.isRegularFile(path)) {
        return Optional.empty();
      }
      try (JarFile jar = new JarFile(path.toFile())) {
        JarEntry entry = jar.getJarEntry(POM_PROPERTIES);
        if (entry == null) {
          return Optional.empty();
        }
        Properties props = new Properties();
        try (InputStream in = jar.getInputStream(entry)) {
          props.load(in);
        }
        return Optional.ofNullable(props.getProperty("version"));
      }
    } catch (IOException | URISyntaxException | RuntimeException e) {
      return Optional.empty();
    }
  }

  public static int majorOf(String version) {
    return Integer.parseInt(version.split("\\.")[0]);
  }
}
