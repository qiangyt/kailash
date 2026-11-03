/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.SQLException;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JpaCredentialGroupStore implements CredentialGroupStore {

  private static final int SQLITE_CONSTRAINT_ERROR_CODE = 19;

  private final CredentialGroupRepository repository;

  @PersistenceContext private EntityManager entityManager;

  public JpaCredentialGroupStore(CredentialGroupRepository repository) {
    this.repository = repository;
  }

  @Override
  public Optional<GroupCredentials> find(String category, String instanceName, String username) {
    return repository
        .findByCategoryAndInstanceNameAndUsername(category, instanceName, username)
        .map(entity -> new GroupCredentials(entity.getUsername(), entity.getPassword()));
  }

  @Transactional
  @Override
  public void create(String category, String instanceName, String username, String password) {
    try {
      entityManager.persist(
          new CredentialGroupEntity(category, instanceName, username, password, 0));

      entityManager.flush();
    } catch (RuntimeException ex) {
      DataIntegrityViolationException violation = asConstraintViolation(ex);
      if (violation != null) {
        throw violation;
      }
      throw ex;
    }
  }

  @Transactional
  @Override
  public void increment(String category, String instanceName, String username) {
    if (repository.incrementCount(category, instanceName, username) == 0) {
      throw missingGroup(category, instanceName, username);
    }
  }

  @Transactional
  @Override
  public boolean decrementAndRemoveIfZero(String category, String instanceName, String username) {
    if (repository.decrementCount(category, instanceName, username) == 0) {
      throw missingGroup(category, instanceName, username);
    }
    return repository.deleteIfZero(category, instanceName, username) > 0;
  }

  @Transactional
  @Override
  public void delete(String category, String instanceName, String username) {
    repository.deleteByCategoryAndInstanceNameAndUsername(
        category, instanceName, username);
  }

  @Override
  public Set<String> list(String category, String instanceName) {
    return repository.findUsernamesByCategoryAndInstanceName(category, instanceName);
  }

  @Override
  public Set<String> findInstanceNames(String category, String username) {
    return repository.findInstanceNamesByCategoryAndUsername(category, username);
  }

  @Transactional
  @Override
  public void saveGroupHex(String category, String instanceName, String username, String hex) {
    if (repository.updateGroupHex(category, instanceName, username, hex) == 0) {
      throw missingGroup(category, instanceName, username);
    }
  }

  @Override
  public String findGroupHex(String category, String instanceName, String username) {
    return repository
        .findByCategoryAndInstanceNameAndUsername(category, instanceName, username)
        .map(CredentialGroupEntity::getGroupHex)
        .orElse(null);
  }

  private SystemException missingGroup(String category, String instanceName, String username) {
    return new SystemException(
        SystemErrorCode.ILLEGAL_STATE,
        "credential group does not exist: "
            + category
            + "/"
            + instanceName
            + "/"
            + username
            + " (inconsistent state, please investigate)");
  }

  static DataIntegrityViolationException asConstraintViolation(RuntimeException ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof SQLException sql && sql.getErrorCode() == SQLITE_CONSTRAINT_ERROR_CODE) {
        return new DataIntegrityViolationException(sql.getMessage(), ex);
      }
    }
    return null;
  }
}
