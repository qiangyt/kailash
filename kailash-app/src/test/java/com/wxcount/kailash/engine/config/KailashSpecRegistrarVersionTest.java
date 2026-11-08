/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.util.SdkVersions;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KailashSpecRegistrarVersionTest {

  private static SlotDriver stubDriver(String category) {
    return new MinimalStubSlotDriver(category) {};
  }

  private static SlotDriverRegistry registryOf(SlotDriver driver) {
    return new SlotDriverRegistry(List.of(driver));
  }

  @Test
  @DisplayName(
      "version reconciliation: driver manifest major matches engine -> compatible, allowed")
  void versionReconcile_compatibleMajor_passes() {
    SlotDriverRegistry drivers = registryOf(stubDriver("demo"));
    Function<Class<?>, Optional<String>> manifestReader = cls -> Optional.of("0.9.9");

    assertThatCode(
            () ->
                KailashSpecRegistrar.versionReconcile(
                    drivers, Optional.of("0.1.0"), manifestReader))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "version reconciliation: driver manifest major mismatches engine -> fail-fast (CONFIGURATION_ERROR)")
  void versionReconcile_majorMismatch_failsFast() {
    SlotDriverRegistry drivers = registryOf(stubDriver("demo"));
    Function<Class<?>, Optional<String>> manifestReader = cls -> Optional.of("1.0.0");

    assertThatThrownBy(
            () ->
                KailashSpecRegistrar.versionReconcile(
                    drivers, Optional.of("0.1.0"), manifestReader))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("demo")
        .hasMessageContaining("1.0.0")
        .hasMessageContaining("0.1.0")
        .hasMessageContaining("incompatible");
  }

  @Test
  @DisplayName("version reconciliation: driver manifest missing (empty) -> warn, tolerated")
  void versionReconcile_missingManifest_warnsAndPasses() {
    SlotDriverRegistry drivers = registryOf(stubDriver("demo"));
    Function<Class<?>, Optional<String>> manifestReader = cls -> Optional.empty();

    assertThatCode(
            () ->
                KailashSpecRegistrar.versionReconcile(
                    drivers, Optional.of("0.1.0"), manifestReader))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "version reconciliation: engine sdk not a jar (empty) -> skip entirely (no reconciliation, no throw even if driver major mismatches)")
  void versionReconcile_engineSdkNotJar_skips() {
    SlotDriverRegistry drivers = registryOf(stubDriver("demo"));

    Function<Class<?>, Optional<String>> manifestReader = cls -> Optional.of("9.9.9");

    assertThatCode(
            () -> KailashSpecRegistrar.versionReconcile(drivers, Optional.empty(), manifestReader))
        .doesNotThrowAnyException();
  }

  private static Path miniJar(Path dir, String entryName, String content) throws Exception {
    Path jar = dir.resolve("fixture-" + entryName.hashCode() + ".jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry(entryName));
      out.write(content.getBytes());
      out.closeEntry();
    }
    return jar;
  }

  @Test
  @DisplayName(
      "currentSdkVersion: exploded classpath (directory form) -> empty; jar form -> pom.properties version")
  void currentSdkVersion_matchesClasspathForm() throws Exception {

    URL location = SlotSpec.class.getProtectionDomain().getCodeSource().getLocation();
    boolean jarForm = Files.isRegularFile(Path.of(location.toURI()));
    assertThat(SdkVersions.currentSdkVersion(location).isPresent()).isEqualTo(jarForm);
  }

  @Test
  @DisplayName("currentSdkVersion: jar with pom.properties -> the version value")
  void currentSdkVersion_jarWithPomProperties_version(@TempDir Path tmp) throws Exception {
    Path jar =
        miniJar(tmp, "META-INF/maven/com.wxcount/kailash-sdk/pom.properties", "version=9.9.9\n");
    assertThat(SdkVersions.currentSdkVersion(jar.toUri().toURL())).contains("9.9.9");
  }

  @Test
  @DisplayName("currentSdkVersion: jar without a pom.properties entry -> empty")
  void currentSdkVersion_jarWithoutPomProperties_empty(@TempDir Path tmp) throws Exception {
    Path jar = miniJar(tmp, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n");
    assertThat(SdkVersions.currentSdkVersion(jar.toUri().toURL())).isEmpty();
  }

  @Test
  @DisplayName("currentSdkVersion: exploded directory form -> empty (no pom.properties to read)")
  void currentSdkVersion_explodedDir_empty(@TempDir Path tmp) throws Exception {
    assertThat(SdkVersions.currentSdkVersion(tmp.toUri().toURL())).isEmpty();
  }

  @Test
  @DisplayName("currentSdkVersion: invalid location (null) -> caught -> empty")
  void currentSdkVersion_nullLocation_empty() {
    assertThat(SdkVersions.currentSdkVersion((URL) null)).isEmpty();
  }
}
