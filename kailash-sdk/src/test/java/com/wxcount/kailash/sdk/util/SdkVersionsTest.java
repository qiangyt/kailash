/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.util;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class SdkVersionsTest {

  @TempDir Path tempDir;

  @Test
  void classLoaderWithSdkJar_readsPomPropertiesVersion() throws Exception {
    Path jar = tempDir.resolve("kailash-sdk-test.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("META-INF/maven/com.wxcount/kailash-sdk/pom.properties"));
      out.write("version=1.2.3\n".getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }

    try (URLClassLoader loader = isolatedLoader(jar.toUri().toURL())) {
      assertThat(SdkVersions.currentSdkVersion(loader)).contains("1.2.3");
    }
  }

  @Test
  void classLoaderWithExplodedDirectory_returnsEmpty() throws Exception {
    try (URLClassLoader loader = isolatedLoader(tempDir.toUri().toURL())) {
      assertThat(SdkVersions.currentSdkVersion(loader)).isEmpty();
    }
  }

  private static URLClassLoader isolatedLoader(URL location) {
    return new URLClassLoader(new URL[] {location}, null);
  }
}
