/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(
    name = "ka_credential_group",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_ka_credential_group_category_instance_username",
            columnNames = {"category", "instance_name", "username"}))
public class CredentialGroupEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false, length = 64)
  private String category;

  @Column(nullable = false, length = 64)
  private String instanceName;

  @Column(nullable = false)
  private String username;

  @Column(nullable = false)
  private String password;

  @Column(nullable = false)
  private int slotCount;

  @Column private String groupHex;

  public CredentialGroupEntity() {

  }

  public CredentialGroupEntity(
      String category, String instanceName, String username, String password, int slotCount) {
    this.category = category;
    this.instanceName = instanceName;
    this.username = username;
    this.password = password;
    this.slotCount = slotCount;
  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
  }

  public String getInstanceName() {
    return instanceName;
  }

  public void setInstanceName(String instanceName) {
    this.instanceName = instanceName;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public int getSlotCount() {
    return slotCount;
  }

  public void setSlotCount(int slotCount) {
    this.slotCount = slotCount;
  }

  public String getGroupHex() {
    return groupHex;
  }

  public void setGroupHex(String groupHex) {
    this.groupHex = groupHex;
  }
}
