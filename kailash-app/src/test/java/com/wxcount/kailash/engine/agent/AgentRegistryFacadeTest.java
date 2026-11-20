/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.service.AgentRegistryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.UserManagementService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRegistryFacadeTest {

  private final AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
  private final InstanceService instanceService = mock(InstanceService.class);
  private final UserManagementService userManagementService = mock(UserManagementService.class);
  private final AuditService auditService = mock(AuditService.class);

  private AgentRegistryFacade facade() {
    java.util.concurrent.atomic.AtomicReference<AgentRegistryFacade> holder =
        new java.util.concurrent.atomic.AtomicReference<>();
    org.springframework.beans.factory.ObjectFactory<AgentRegistryFacade> self = holder::get;

    AgentRegistryFacade facade =
        new AgentRegistryFacade(
            agentRegistryService,
            instanceService,
            userManagementService,
            new AgentOperationProperties(),
            auditService,
            self);
    holder.set(facade);
    return facade;
  }

  private static UserEntity agentAccount(String username, String pool, String tenantId) {
    UserEntity user = new UserEntity();
    user.setUsername(username);
    user.setRole(com.wxcount.kailash.sdk.auth.UserRole.AGENT);
    user.setAgentPool(pool);
    user.setTenantId(tenantId);
    return user;
  }

  @Test
  void heartbeat_rejectsUnregisteredInstance() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "ghost-1")).thenReturn(Optional.empty());

    com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest request =
        new com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest(
            List.of(
                new com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest
                    .AgentInstanceHealth("ghost-1", "postgresql", true, null)));

    assertThatThrownBy(() -> facade.heartbeatInTransaction("agent-a", request.instances()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("register it first");
  }

  @Test
  void heartbeat_rejectsForeignOwnership() {
    AgentRegistryFacade facade = facade();
    InstanceEntity instance = new InstanceEntity();
    instance.setCategory("postgresql");
    instance.setName("pg-1");
    instance.setOrigin(InstanceEntity.ORIGIN_AGENT);
    instance.setAgentId("agent-b");
    when(instanceService.findInstance("postgresql", "pg-1")).thenReturn(Optional.of(instance));

    com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest request =
        new com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest(
            List.of(
                new com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest
                    .AgentInstanceHealth("pg-1", "postgresql", true, null)));

    assertThatThrownBy(() -> facade.heartbeatInTransaction("agent-a", request.instances()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("does not belong to agent agent-a");
  }

  @Test
  void applyStaleAgent_skipsWhenHeartbeatAlreadyResumed() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now());
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));

    Instant now = Instant.now();
    facade.applyStaleAgent("agent-a", now, now.minusSeconds(30));

    verify(instanceService, never()).listAgentInstances( anyString());

  }

  @Test
  void applyStaleAgent_noopWhenNothingMarked() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(120));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    when(instanceService.listStaleMarkedAgentInstances()).thenReturn(List.of());

    Instant now = Instant.now();
    facade.applyStaleAgent("agent-a", now, now.minusSeconds(30));

    verify(auditService, never()).record( any());

  }

  @Test
  void register_rejectsAccountWithoutPool() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-relay", null, null);
    when(userManagementService.requireByUsername("agent-relay")).thenReturn(account);

    com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest request =
        new com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest(
            List.of(
                new com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", "16", "pg:5432", null, 10, null, null)));

    assertThatThrownBy(
            () ->
                facade.register(
                    new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
                        "u", "agent-relay", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
                    request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("carries no agent pool");
  }

  @Test
  void register_rejectsTenantPoolWithoutTenant() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-ten", "TENANT", null);
    when(userManagementService.requireByUsername("agent-ten")).thenReturn(account);

    com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest request =
        new com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest(
            List.of(
                new com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", "16", "pg:5432", null, 10, "site-main", null)));

    assertThatThrownBy(
            () ->
                facade.register(
                    new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
                        "u", "agent-ten", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
                    request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("carries no tenant");
  }
}
