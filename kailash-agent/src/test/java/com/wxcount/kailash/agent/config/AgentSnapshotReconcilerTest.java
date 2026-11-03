/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSnapshotReconcilerTest {

  @TempDir Path dir;

  private AgentSnapshotReconciler reconciler;

  @BeforeEach
  void setUp() {

    reconciler = new AgentSnapshotReconciler(dir);
  }

  @Test
  void liveRefFileKept_orphanAndTmpDeleted() throws IOException {
    Files.writeString(dir.resolve("live-ref.snap"), "live");
    Files.writeString(dir.resolve("orphan-ref.snap"), "orphan");
    Files.writeString(dir.resolve("writing.snap.tmp-uuid-1"), "tmp");
    Files.writeString(dir.resolve("unrelated.txt"), "keep");

    Instant fetchedAt = Instant.now().plus(AgentSnapshotReconciler.RECENT_WINDOW.multipliedBy(2));

    int removed = reconciler.reconcile(Set.of("live-ref"), fetchedAt);

    assertThat(removed).isEqualTo(2);
    assertThat(Files.exists(dir.resolve("live-ref.snap"))).isTrue();
    assertThat(Files.exists(dir.resolve("orphan-ref.snap"))).isFalse();
    assertThat(Files.exists(dir.resolve("writing.snap.tmp-uuid-1"))).isFalse();
    assertThat(Files.exists(dir.resolve("unrelated.txt"))).isTrue();
  }

  @Test
  void missingDirIsNoOp() {
    AgentSnapshotReconciler missing = new AgentSnapshotReconciler(dir.resolve("no-such-dir"));

    assertThat(missing.reconcile(Set.of(), Instant.now())).isZero();
  }

  @Test
  void recentlyModifiedOrphanSkipped_inFlightProtection() throws IOException {
    Path orphan = dir.resolve("in-flight-ref.snap");
    Files.writeString(orphan, "payload");

    Instant fetchedAt = Instant.now();

    int removed = reconciler.reconcile(Set.of(), fetchedAt);

    assertThat(removed).isZero();
    assertThat(Files.exists(orphan)).isTrue();
  }

  @Test
  void oldOrphanDeleted_outsideRecentWindow() throws IOException {
    Path orphan = dir.resolve("stale-orphan.snap");
    Files.writeString(orphan, "payload");

    Instant fetchedAt = Instant.now().plus(AgentSnapshotReconciler.RECENT_WINDOW.multipliedBy(2));

    int removed = reconciler.reconcile(Set.of(), fetchedAt);

    assertThat(removed).isEqualTo(1);
    assertThat(Files.exists(orphan)).isFalse();
  }

  @Test
  void deleteFailureSkipsFileAndContinues() throws IOException {
    Path stuck = dir.resolve("stuck-orphan.snap");
    Files.createDirectory(stuck);
    Files.writeString(stuck.resolve("child"), "x");
    Files.writeString(dir.resolve("deletable-orphan.snap"), "orphan");
    Instant fetchedAt = Instant.now().plus(AgentSnapshotReconciler.RECENT_WINDOW.multipliedBy(2));

    int removed = reconciler.reconcile(Set.of(), fetchedAt);

    assertThat(removed).isEqualTo(1);
    assertThat(Files.exists(stuck)).isTrue();
    assertThat(Files.exists(dir.resolve("deletable-orphan.snap"))).isFalse();
  }
}
