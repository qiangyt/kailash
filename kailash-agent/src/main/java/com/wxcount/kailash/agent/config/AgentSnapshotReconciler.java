/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AgentSnapshotReconciler {

  static final Duration RECENT_WINDOW = Duration.ofSeconds(60);

  private final Path dir;

  public AgentSnapshotReconciler(Path dir) {
    this.dir = dir;
  }

  public int reconcile(Set<String> liveRefs, Instant refsFetchedAt) {
    if (!Files.isDirectory(dir)) {
      return 0;
    }
    Instant recentCutoff = refsFetchedAt.minus(RECENT_WINDOW);
    int removed = 0;
    try (Stream<Path> files = Files.list(dir)) {
      for (Path file : (Iterable<Path>) files::iterator) {

        Path fileName = file.getFileName();
        if (fileName == null) {
          continue;
        }
        String name = fileName.toString();
        boolean orphanSnap =
            name.endsWith(FileSystemSnapshotStore.suffix())
                && !name.contains(FileSystemSnapshotStore.tmpInfix())
                && !liveRefs.contains(
                    name.substring(0, name.length() - FileSystemSnapshotStore.suffix().length()));
        boolean tmpResidual = name.contains(FileSystemSnapshotStore.tmpInfix());
        if (!orphanSnap && !tmpResidual) {
          continue;
        }
        if (isModifiedAfter(file, recentCutoff)) {

          log.debug(
              "[agent-snapshot-reconcile] skip recently modified file (in-flight?): {}", name);
          continue;
        }
        try {
          Files.deleteIfExists(file);
          removed++;
          log.info("[agent-snapshot-reconcile] removed orphan file: {}", name);
        } catch (IOException e) {
          log.error("[agent-snapshot-reconcile] delete failed, file={}", name, e);
        }
      }
    } catch (IOException | UncheckedIOException e) {
      log.error("[agent-snapshot-reconcile] scan failed, dir={}", dir, e);
      return removed;
    }
    if (removed > 0) {
      log.info("[agent-snapshot-reconcile] done, dir={}, removed={}", dir, removed);
    }
    return removed;
  }

  private static boolean isModifiedAfter(Path file, Instant cutoff) {
    try {
      return Files.getLastModifiedTime(file).toInstant().isAfter(cutoff);
    } catch (IOException e) {
      log.debug("[agent-snapshot-reconcile] mtime read failed, treat as old: {}", file, e);
      return false;
    }
  }
}
