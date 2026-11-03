/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import java.util.List;

public interface InstancesApi {

  InstanceDescriptor registerInstance(
      String category, String name, InstanceRegistration registration);

  void deregisterInstance(String category, String name);

  List<InstanceDescriptor> listInstances(String category);
}
