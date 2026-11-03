/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.store;

import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class SnapshotStoreReconciler {

  private final SnapshotRepository snapshotRepository;
  private final Path dir;

  public SnapshotStoreReconciler(SnapshotRepository snapshotRepository, Path dir) {
    this.snapshotRepository = snapshotRepository;
    this.dir = dir;
  }

  public int reconcile() {
    if (!Files.isDirectory(dir)) {
      return 0;
    }
    Set<String> liveRefs;
    try {
      liveRefs = new HashSet<>(snapshotRepository.findAllRefs());
    } catch (RuntimeException e) {

      log.error("[snapshot-reconcile] load live refs failed, dir={}", dir, e);
      return 0;
    }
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
        try {
          Files.deleteIfExists(file);
          removed++;
          log.info("[snapshot-reconcile] removed residual file: {}", name);
        } catch (IOException e) {
          log.error("[snapshot-reconcile] delete failed, file={}", name, e);
        }
      }
    } catch (IOException | UncheckedIOException e) {
      log.error("[snapshot-reconcile] scan failed, dir={}", dir, e);
      return removed;
    }
    if (removed > 0) {
      log.info("[snapshot-reconcile] done, removed={}", removed);
    }
    return removed;
  }
}
