/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.store;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

@SuppressFBWarnings(
    value = "DMI_HARDCODED_ABSOLUTE_FILENAME",
    justification =
        "default directory is deliberately an in-container absolute path (aligned with the sqlite"
            + " /data/kailash.db volume convention); overridable via configuration")
@ConfigurationProperties(prefix = "kailash.snapshot")
public class SnapshotStoreProperties {

  private Path dir = Path.of("/data/snapshots");

  private long maxBytes = 512L * 1024 * 1024;

  public Path getDir() {
    return dir;
  }

  public void setDir(Path dir) {
    this.dir = dir;
  }

  public long getMaxBytes() {
    return maxBytes;
  }

  public void setMaxBytes(long maxBytes) {
    this.maxBytes = maxBytes;
  }
}
