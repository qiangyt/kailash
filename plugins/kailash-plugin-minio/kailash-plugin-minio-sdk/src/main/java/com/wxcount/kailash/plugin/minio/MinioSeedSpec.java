/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@JsonTypeName("minio")
public class MinioSeedSpec extends SeedSpec {

  @Schema(description = "Objects put into this slot's bucket at provision (bucket implied).")
  private final List<Entry> entries;

  public MinioSeedSpec(@JsonProperty("entries") List<Entry> entries) {
    this.entries = entries == null ? List.of() : entries;
  }

  @Override
  public String category() {
    return "minio";
  }

  @Override
  public boolean isEmpty() {
    return entries.isEmpty();
  }

  @JsonProperty("entries")
  public List<Entry> entries() {
    return entries;
  }

  public record Entry(String objectKey, byte[] content, String contentType) {
    public Entry {
      if (objectKey == null || objectKey.isEmpty()) {
        throw new BadRequestException(
            SystemErrorCode.INVALID_ARGUMENT, "objectKey must not be empty");
      }
      if (content == null) {
        throw new BadRequestException(SystemErrorCode.INVALID_ARGUMENT, "content must not be null");
      }
    }
  }
}
