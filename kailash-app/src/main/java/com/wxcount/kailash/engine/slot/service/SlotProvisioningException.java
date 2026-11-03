/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

public class SlotProvisioningException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final RuntimeException failure;

  public SlotProvisioningException(RuntimeException failure) {
    super(failure);
    this.failure = failure;
  }

  public RuntimeException failure() {
    return failure;
  }
}
