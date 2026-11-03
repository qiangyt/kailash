/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.store;

import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class FileSystemSnapshotStoreTest {

  @TempDir Path tempDir;

  private FileSystemSnapshotStore newStore() {
    SnapshotStoreProperties props = new SnapshotStoreProperties();
    props.setDir(tempDir.resolve("snapshots"));
    return new FileSystemSnapshotStore(props);
  }

  @Test
  void save_load_roundtrip() {
    FileSystemSnapshotStore store = newStore();
    byte[] payload = {1, 2, 3, (byte) 0xFF, 0};
    store.save("pg-snap-abc", payload);
    assertThat(store.load("pg-snap-abc")).isEqualTo(payload);
  }

  @Test
  void save_createsDirLazily_andWritesSnapFile() throws Exception {
    FileSystemSnapshotStore store = newStore();
    store.save("es-snap-x", "hello".getBytes());
    assertThat(tempDir.resolve("snapshots/es-snap-x.snap")).hasContent("hello");

    try (Stream<Path> entries = Files.list(tempDir.resolve("snapshots"))) {
      assertThat(entries.filter(p -> p.toString().contains(".tmp-"))).isEmpty();
    }
  }

  @Test
  void persistence_acrossInstances() {

    newStore().save("redis-snap-r", new byte[] {9, 9});
    assertThat(newStore().load("redis-snap-r")).isEqualTo(new byte[] {9, 9});
  }

  @Test
  void load_missing_throwsNotFound() {
    assertThatThrownBy(() -> newStore().load("mysql-snap-ghost"))
        .isInstanceOf(SnapshotNotFoundException.class)
        .hasMessageContaining("mysql-snap-ghost");
  }

  @Test
  void delete_idempotent() {
    FileSystemSnapshotStore store = newStore();
    store.save("minio-snap-m", new byte[] {1});
    store.delete("minio-snap-m");
    store.delete("minio-snap-m");
    assertThatThrownBy(() -> store.load("minio-snap-m"))
        .isInstanceOf(SnapshotNotFoundException.class);
  }

  @Test
  void save_overwritesSameRef() {
    FileSystemSnapshotStore store = newStore();
    store.save("hatchet-snap-h", new byte[] {1});
    store.save("hatchet-snap-h", new byte[] {2, 2});
    assertThat(store.load("hatchet-snap-h")).isEqualTo(new byte[] {2, 2});
  }

  @Test
  void size_returnsPayloadBytes() {
    FileSystemSnapshotStore store = newStore();
    store.save("size-ref", "0123456789".getBytes(StandardCharsets.UTF_8));
    assertThat(store.size("size-ref")).isEqualTo(10);
  }

  @Test
  void size_missing_throwsNotFound() {
    FileSystemSnapshotStore store = newStore();
    assertThatThrownBy(() -> store.size("no-such-ref"))
        .isInstanceOf(SnapshotNotFoundException.class);
  }

  @Test
  void size_ioFailure_throwsStoreException() throws Exception {

    assumeFalse(System.getProperty("user.name").equals("root"));
    FileSystemSnapshotStore store = newStore();
    store.save("io-ref", new byte[0]);

    Files.setPosixFilePermissions(store.dir(), PosixFilePermissions.fromString("---------"));
    try {
      assertThatThrownBy(() -> store.size("io-ref")).isInstanceOf(SnapshotStoreException.class);
    } finally {
      Files.setPosixFilePermissions(store.dir(), PosixFilePermissions.fromString("rwx------"));
    }
  }

  @Test
  void size_nullRef_rejected() {
    FileSystemSnapshotStore store = newStore();
    assertThatThrownBy(() -> store.size(null)).isInstanceOf(SnapshotStoreException.class);
  }

  @Test
  void save_rejectsIllegalRef() {
    FileSystemSnapshotStore store = newStore();
    assertThatThrownBy(() -> store.save("../escape", new byte[] {1}))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("../escape");
    assertThatThrownBy(() -> store.save("a/b", new byte[] {1}))
        .isInstanceOf(SnapshotStoreException.class);
    assertThatThrownBy(() -> store.save("a b", new byte[] {1}))
        .isInstanceOf(SnapshotStoreException.class);
  }

  @Test
  void save_rejectsOversize() {
    SnapshotStoreProperties props = new SnapshotStoreProperties();
    props.setDir(tempDir.resolve("snapshots"));
    props.setMaxBytes(4);
    FileSystemSnapshotStore store = new FileSystemSnapshotStore(props);
    assertThatThrownBy(() -> store.save("pg-snap-big", new byte[5]))
        .isInstanceOf(SnapshotStoreException.class)
        .hasMessageContaining("max-bytes");
  }

  @Test
  void save_emptyPayload_ok() {
    FileSystemSnapshotStore store = newStore();
    store.save("demo-snap-e", new byte[0]);
    assertThat(store.load("demo-snap-e")).isEmpty();
  }

  @Test
  void save_load_roundtrip_16MB() {
    FileSystemSnapshotStore store = newStore();
    byte[] payload = new byte[16 * 1024 * 1024];

    for (int i = 0; i < payload.length; i++) {
      payload[i] = (byte) (i % 251);
    }
    store.save("pg-snap-large", payload);
    assertThat(store.load("pg-snap-large")).isEqualTo(payload);
  }
}
