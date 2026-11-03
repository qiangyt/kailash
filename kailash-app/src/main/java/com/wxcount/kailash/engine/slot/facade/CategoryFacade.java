/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import com.wxcount.kailash.sdk.api.CategoriesApi;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.CategoryDetail;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j
public class CategoryFacade implements CategoriesApi {

  private final CategoryService categoryService;
  private final InstanceService instanceService;
  private final CategoryEnablement enablement;
  private final AuditService auditService;

  public CategoryFacade(
      CategoryService categoryService,
      InstanceService instanceService,
      CategoryEnablement enablement,
      AuditService auditService) {
    this.categoryService = categoryService;
    this.instanceService = instanceService;
    this.enablement = enablement;
    this.auditService = auditService;
  }

  @Override
  @Transactional(readOnly = true)
  public List<CategoryInfo> listCategories() {
    return categoryService.listCategories(Authz.tenantOf(AuthContext.get()));
  }

  @Override
  @Transactional(readOnly = true)
  public CategoryDetail getCategoryDetail(String category) {
    return categoryService.getCategoryDetail(category, Authz.tenantOf(AuthContext.get()));
  }

  @Override
  @Transactional
  public void enable(String category) {

    long startMillis = System.currentTimeMillis();
    Authz.requireRoot(AuthContext.get(), "category enable/disable");
    categoryService.requireKnown(category);
    enablement.setEnabled(category, true);
    log.info(
        "[category] enabled: category={}, operator={}", category, AuthContext.get().username());
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.CATEGORY_ENABLE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .category(category)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .durationMs(System.currentTimeMillis() - startMillis)
            .detailJson(enabledDetailJson(true))
            .build());
  }

  @Override
  @Transactional
  public void disable(String category) {

    long startMillis = System.currentTimeMillis();
    Authz.requireRoot(AuthContext.get(), "category enable/disable");
    categoryService.requireKnown(category);
    long active = -1;
    try {
      instanceService.lockAllForCategory(category);
      active = categoryService.countActiveSlots(category);
      if (active > 0) {
        throw new ConflictException(
            SlotErrorCode.SLOT_STATE_CONFLICT,
            "category " + category + " has " + active + " slots, release them first");
      }
      enablement.setEnabled(category, false);
    } catch (ConflictException e) {

      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.CATEGORY_DISABLE)
              .outcome(AuditEventRecord.OUTCOME_FAILURE)
              .category(category)
              .operator(AuthContext.get().username())
              .triggerSource(TriggerSource.API)
              .failureReason(e.toString())
              .durationMs(System.currentTimeMillis() - startMillis)
              .detailJson(active >= 0 ? activeSlotCountDetailJson(active) : null)
              .build());
      throw e;
    }
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.CATEGORY_DISABLE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .category(category)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .durationMs(System.currentTimeMillis() - startMillis)
            .detailJson(enabledDetailJson(false))
            .build());
    log.info(
        "[category] disabled: category={}, operator={}, activeSlots={}",
        category,
        AuthContext.get().username(),
        active);
  }

  private static String enabledDetailJson(boolean enabled) {
    return KailashMetaJson.mapper().writeValueAsString(Map.of("enabled", enabled));
  }

  private static String activeSlotCountDetailJson(long active) {
    return KailashMetaJson.mapper().writeValueAsString(Map.of("activeSlotCount", active));
  }
}
