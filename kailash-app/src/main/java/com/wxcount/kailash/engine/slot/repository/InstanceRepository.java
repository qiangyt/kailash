/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstanceRepository extends JpaRepository<InstanceEntity, Long> {

  Optional<InstanceEntity> findByCategoryAndName(String category, String name);

  List<InstanceEntity> findByCategoryAndTenantId(String category, String tenantId);

  @Modifying
  @Query("delete from InstanceEntity i where i.category = :category and i.name = :name")
  void deleteByCategoryAndName(String category, String name);

  List<InstanceEntity> findByCategory(String category);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select e from InstanceEntity e where e.category = :category order by e.name")
  List<InstanceEntity> findByCategoryForUpdate(@Param("category") String category);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select e from InstanceEntity e where e.category = :category and e.name = :name")
  Optional<InstanceEntity> findByCategoryAndNameForUpdate(
      @Param("category") String category, @Param("name") String name);

  @Modifying
  @Query(
      "update InstanceEntity e set e.healthy = :healthy, e.lastProbeAt = :at,"
          + " e.lastProbeDetail = :detail, e.probeFailures = :failures"
          + " where e.category = :category and e.name = :name")
  int updateHealth(
      @Param("category") String category,
      @Param("name") String name,
      @Param("healthy") boolean healthy,
      @Param("at") Instant at,
      @Param("detail") String detail,
      @Param("failures") int failures);

  List<InstanceEntity> findByOriginAndAgentId(String origin, String agentId);

  List<InstanceEntity> findByOriginAndHealthyFalseAndLastProbeDetailStartingWith(
      String origin, String prefix);

  @Modifying
  @Query(
      "update InstanceEntity e set e.healthy = :healthy, e.lastProbeAt = :at,"
          + " e.lastProbeDetail = :detail"
          + " where e.category = :category and e.name = :name and e.origin = 'AGENT'"
          + " and e.agentId = :agentId")
  int updateAgentHealth(
      @Param("category") String category,
      @Param("name") String name,
      @Param("agentId") String agentId,
      @Param("healthy") boolean healthy,
      @Param("at") Instant at,
      @Param("detail") String detail);

  @Modifying
  @Query(
      "update InstanceEntity e set e.healthy = :healthy, e.lastProbeAt = :at,"
          + " e.lastProbeDetail = :detail"
          + " where e.category = :category and e.name = :name and e.origin = 'AGENT'"
          + " and e.agentId = :agentId"
          + " and e.lastProbeDetail like concat(:stalePrefix, '%')")
  int updateAgentHealth(
      @Param("category") String category,
      @Param("name") String name,
      @Param("agentId") String agentId,
      @Param("healthy") boolean healthy,
      @Param("at") Instant at,
      @Param("detail") String detail,
      @Param("stalePrefix") String stalePrefix);
}
