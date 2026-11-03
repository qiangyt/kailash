/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import java.util.List;
import java.util.Optional;

public interface InstanceCatalog {

  InstanceHandle require(String category, String name);

  Optional<InstanceHandle> find(String category, String name);

  List<InstanceHandle> list(String category);
}
