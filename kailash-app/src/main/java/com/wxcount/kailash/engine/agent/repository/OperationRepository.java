/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OperationRepository
    extends JpaRepository<OperationEntity, String>, OperationRepositoryCustom {

  List<OperationEntity> findByAgentIdAndStatusOrderByCreatedAtAsc(
      String agentId, OperationStatus status);

  long countByAgentIdAndStatusIn(String agentId, Collection<OperationStatus> statuses);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update OperationEntity o set o.status ="
          + " com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus.DISPATCHED,"
          + " o.dispatchedAt = :dispatchedAt where o.id = :id and o.status ="
          + " com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus.PENDING")
  int markDispatched(@Param("id") String id, @Param("dispatchedAt") Instant dispatchedAt);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update OperationEntity o set o.status = :status, o.result = :result,"
          + " o.finishedAt = :finishedAt where o.id = :id and o.agentId = :agentId and o.status ="
          + " com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus.DISPATCHED")
  int complete(
      @Param("id") String id,
      @Param("agentId") String agentId,
      @Param("status") OperationStatus status,
      @Param("result") String result,
      @Param("finishedAt") Instant finishedAt);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update OperationEntity o set o.result = :result where o.id = :id and o.agentId = :agentId"
          + " and o.status ="
          + " com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus.CANCELLED"
          + " and o.result is null")
  int recordCancelled(
      @Param("id") String id, @Param("agentId") String agentId, @Param("result") String result);

  List<OperationEntity> findBySlotIdAndOpAndStatusIn(
      String slotId, OperationType op, Collection<OperationStatus> statuses);

  List<OperationEntity> findByOpAndStatusAndDispatchedAtBefore(
      OperationType op, OperationStatus status, Instant cutoff);

  List<OperationEntity> findByStatusInAndFinishedAtBefore(
      Collection<OperationStatus> statuses, Instant cutoff, Limit limit);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from OperationEntity o where o.id in :ids")
  int deleteByIdIn(@Param("ids") Collection<String> ids);
}
