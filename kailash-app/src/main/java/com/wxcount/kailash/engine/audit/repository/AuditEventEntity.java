/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

@SuppressWarnings({
  "PMD.UnnecessaryConstructor",
  "PMD.UncommentedEmptyConstructor",
  "PMD.TooManyFields"
})
@Entity
@Table(
    name = "ka_audit_event",
    indexes = {
      @Index(name = "idx_ka_audit_slot", columnList = "slot_id"),
      @Index(name = "idx_ka_audit_caller", columnList = "caller_app, caller_run"),
      @Index(name = "idx_ka_audit_category_time", columnList = "category, occurred_at"),
      @Index(name = "idx_ka_audit_occurred_at", columnList = "occurred_at")
    })
public class AuditEventEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false, length = 32)
  private String eventType;

  @Column(nullable = false)
  private Instant occurredAt;

  @Column(nullable = false, length = 16)
  private String outcome;

  @Column(length = 64)
  private String slotId;

  @Column(length = 64)
  private String category;

  @Column(length = 64)
  private String callerApp;

  @Column(length = 64)
  private String callerRun;

  @Column(nullable = false)
  private String operator;

  @Column(nullable = false, length = 16)
  private String triggerSource;

  private String failureReason;

  private Long durationMs;

  @Column(length = 255)
  private String resourceName;

  @Column(length = 64)
  private String snapshotId;

  private Long slotLifetimeMs;

  @Column(columnDefinition = "text")
  private String detailJson;

  @Column(length = 45)
  private String clientIp;

  public AuditEventEntity() {

  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getEventType() {
    return eventType;
  }

  public void setEventType(String eventType) {
    this.eventType = eventType;
  }

  public Instant getOccurredAt() {
    return occurredAt;
  }

  public void setOccurredAt(Instant occurredAt) {
    this.occurredAt = occurredAt;
  }

  public String getOutcome() {
    return outcome;
  }

  public void setOutcome(String outcome) {
    this.outcome = outcome;
  }

  public String getSlotId() {
    return slotId;
  }

  public void setSlotId(String slotId) {
    this.slotId = slotId;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
  }

  public String getCallerApp() {
    return callerApp;
  }

  public void setCallerApp(String callerApp) {
    this.callerApp = callerApp;
  }

  public String getCallerRun() {
    return callerRun;
  }

  public void setCallerRun(String callerRun) {
    this.callerRun = callerRun;
  }

  public String getOperator() {
    return operator;
  }

  public void setOperator(String operator) {
    this.operator = operator;
  }

  public String getTriggerSource() {
    return triggerSource;
  }

  public void setTriggerSource(String triggerSource) {
    this.triggerSource = triggerSource;
  }

  public String getFailureReason() {
    return failureReason;
  }

  public void setFailureReason(String failureReason) {
    this.failureReason = failureReason;
  }

  public Long getDurationMs() {
    return durationMs;
  }

  public void setDurationMs(Long durationMs) {
    this.durationMs = durationMs;
  }

  public String getResourceName() {
    return resourceName;
  }

  public void setResourceName(String resourceName) {
    this.resourceName = resourceName;
  }

  public String getSnapshotId() {
    return snapshotId;
  }

  public void setSnapshotId(String snapshotId) {
    this.snapshotId = snapshotId;
  }

  public Long getSlotLifetimeMs() {
    return slotLifetimeMs;
  }

  public void setSlotLifetimeMs(Long slotLifetimeMs) {
    this.slotLifetimeMs = slotLifetimeMs;
  }

  public String getDetailJson() {
    return detailJson;
  }

  public void setDetailJson(String detailJson) {
    this.detailJson = detailJson;
  }

  public String getClientIp() {
    return clientIp;
  }

  public void setClientIp(String clientIp) {
    this.clientIp = clientIp;
  }
}
