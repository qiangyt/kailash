/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.store;

import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SnapshotStoreReconcilerTest {

  @TempDir Path tempDir;

  private SnapshotStoreReconciler newReconciler(List<String> dbRefs) {
    SnapshotRepository repo = mock(SnapshotRepository.class);
    when(repo.findAllRefs()).thenReturn(dbRefs);
    return new SnapshotStoreReconciler(repo, tempDir);
  }

  @Test
  void orphanSnap_deleted() throws Exception {
    Files.write(tempDir.resolve("pg-snap-orphan.snap"), new byte[] {1});
    int removed = newReconciler(List.of()).reconcile();
    assertThat(removed).isEqualTo(1);
    assertThat(tempDir.resolve("pg-snap-orphan.snap")).doesNotExist();
  }

  @Test
  void snapWithDbRow_kept() throws Exception {
    Files.write(tempDir.resolve("pg-snap-alive.snap"), new byte[] {1});
    int removed = newReconciler(List.of("pg-snap-alive")).reconcile();
    assertThat(removed).isZero();
    assertThat(tempDir.resolve("pg-snap-alive.snap")).exists();
  }

  @Test
  void tmpResidual_deleted() throws Exception {
    Files.write(tempDir.resolve("es-snap-x.snap.tmp-1234"), new byte[] {1});
    int removed = newReconciler(List.of()).reconcile();
    assertThat(removed).isEqualTo(1);
    assertThat(tempDir.resolve("es-snap-x.snap.tmp-1234")).doesNotExist();
  }

  @Test
  void missingDir_noop() throws Exception {
    Files.delete(tempDir);
    assertThat(newReconciler(List.of()).reconcile()).isZero();
  }
}
