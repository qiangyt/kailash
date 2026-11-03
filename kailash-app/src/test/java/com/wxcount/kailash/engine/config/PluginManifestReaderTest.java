/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class PluginManifestReaderTest {

  @Test
  void readsSdkVersionFromJarManifest(@TempDir Path tmp) throws Exception {
    Path jar = tmp.resolve("fake-driver.jar");
    Manifest mf = new Manifest();
    mf.getMainAttributes().putValue("Manifest-Version", "1.0");
    mf.getMainAttributes().putValue("Kailash-Sdk-Version", "9.9.9");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), mf)) {
      out.putNextEntry(new JarEntry("com/example/Empty.class"));
      out.write(new byte[] {0});
      out.closeEntry();
    }
    assertThat(PluginManifestReader.readSdkVersionFromJar(jar)).contains("9.9.9");
  }

  @Test
  void missingHeaderYieldsEmpty(@TempDir Path tmp) throws Exception {
    Path jar = tmp.resolve("no-header.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("x.txt"));
      out.write("x".getBytes());
      out.closeEntry();
    }
    assertThat(PluginManifestReader.readSdkVersionFromJar(jar)).isEmpty();
  }
}
