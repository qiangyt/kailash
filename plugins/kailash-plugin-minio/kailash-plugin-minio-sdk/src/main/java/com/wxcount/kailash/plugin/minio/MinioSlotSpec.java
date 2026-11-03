/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonTypeName("minio")
public class MinioSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Required bucket name suffix relative to the group prefix "
              + "(full bucket = kg-<grouphex>-<bucket>); validated at construction.")
  private final String bucket;

  @Schema(description = "Optional seed: objects put into this slot's bucket at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = MinioSeedSpec.class)
  @JsonSubTypes(@Type(value = MinioSeedSpec.class, name = "minio"))
  private final MinioSeedSpec seed;

  public MinioSlotSpec(
      @JsonProperty("bucket") String bucket, @JsonProperty("seed") MinioSeedSpec seed) {
    this.bucket = MinioBucketSuffixValidator.validate(bucket);
    this.seed = seed;
  }

  @Override
  public String category() {
    return "minio";
  }

  @Override
  public String resourceName(String slotId) {
    return "minio-bucket-" + slotId;
  }

  @JsonProperty("bucket")
  public String bucket() {
    return bucket;
  }

  @Override
  @JsonProperty("seed")
  public MinioSeedSpec seed() {
    return seed;
  }
}
