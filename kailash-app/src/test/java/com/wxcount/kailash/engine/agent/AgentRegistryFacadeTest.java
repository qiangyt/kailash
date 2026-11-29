/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.service.AgentRegistryService;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.UserManagementService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRegistryFacadeTest {

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  private final AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
  private final InstanceService instanceService = mock(InstanceService.class);
  private final UserManagementService userManagementService = mock(UserManagementService.class);
  private final AuditService auditService = mock(AuditService.class);

  private Logger facadeLogger;

  private ListAppender<ILoggingEvent> facadeLogEvents;
  private Level facadeLoggerOriginalLevel;

  @BeforeEach
  void captureFacadeLogs() {
    facadeLogger = (Logger) LoggerFactory.getLogger(AgentRegistryFacade.class);
    facadeLoggerOriginalLevel = facadeLogger.getLevel();
    facadeLogger.setLevel(Level.DEBUG);
    facadeLogEvents = new ListAppender<>();
    facadeLogEvents.start();
    facadeLogger.addAppender(facadeLogEvents);
  }

  @AfterEach
  void releaseFacadeLogs() {
    facadeLogger.detachAppender(facadeLogEvents);
    facadeLogger.setLevel(facadeLoggerOriginalLevel);
  }

  private AgentRegistryFacade facade() {
    return facade(new AgentOperationProperties());
  }

  private AgentRegistryFacade facade(AgentOperationProperties properties) {

    when(instanceService.updateAgentInstanceHealthGuarded(
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            any(Instant.class),
            anyString(),
            anyInt(),
            anyBoolean(),
            anyInt()))
        .thenReturn(1);
    java.util.concurrent.atomic.AtomicReference<AgentRegistryFacade> holder =
        new java.util.concurrent.atomic.AtomicReference<>();
    org.springframework.beans.factory.ObjectFactory<AgentRegistryFacade> self = holder::get;

    AgentRegistryFacade facade =
        new AgentRegistryFacade(
            agentRegistryService,
            instanceService,
            userManagementService,
            properties,
            new com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties(),
            auditService,
            self);
    holder.set(facade);

    return facade;
  }

  private static UserEntity agentAccount(String username, String pool, String tenantId) {
    UserEntity user = new UserEntity();
    user.setUsername(username);
    user.setRole(UserRole.AGENT);
    user.setAgentPool(pool);
    user.setTenantId(tenantId);
    return user;
  }

  @Test
  void heartbeat_rejectsUnregisteredInstance() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "ghost-1")).thenReturn(Optional.empty());

    AgentMessages.HeartbeatRequest request =
        new AgentMessages.HeartbeatRequest(
            List.of(
                new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                    "ghost-1", "postgresql", true, null, null, null)));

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
    instance.setAgentId("agent-b");
    when(instanceService.findInstance("postgresql", "pg-1")).thenReturn(Optional.of(instance));

    AgentMessages.HeartbeatRequest request =
        new AgentMessages.HeartbeatRequest(
            List.of(
                new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                    "pg-1", "postgresql", true, null, null, null)));

    assertThatThrownBy(() -> facade.heartbeatInTransaction("agent-a", request.instances()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("does not belong to agent agent-a");
  }

  @Test
  void heartbeat_strikeBelowThresholdKeepsInstanceInPlacement() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 1)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(true),
            any(Instant.class),
            anyString(),
            eq(2),
            eq(true),
            eq(1));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] probe strike 2/3 (still in placement)")
                  .contains("instance=postgresql/pg-1");
            });
  }

  @Test
  void heartbeat_strikeAtThresholdFlipsUnhealthyWithWarn() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(false),
            any(Instant.class),
            anyString(),
            eq(3),
            eq(true),
            eq(2));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] instance marked unhealthy by heartbeat")
                  .contains("category=postgresql")
                  .contains("name=pg-1")
                  .contains("probeFailures=3 (threshold 3)")
                  .contains("agent report: healthy=false");
            });
  }

  @Test
  void heartbeat_healthyReportFlipsBackImmediatelyAndZeroesStrikes() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(false, 7)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", true).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(true),
            any(Instant.class),
            anyString(),
            eq(0),
            eq(false),
            eq(7));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.INFO);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] instance marked healthy by heartbeat")
                  .contains("probeFailures cleared (was 7)");
            });
  }

  @Test
  void heartbeat_alreadyDownStaysSilentAndKeepsCounting() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(false, 3)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(false),
            any(Instant.class),
            anyString(),
            eq(4),
            eq(false),
            eq(3));
    assertThat(facadeLogEvents.list)
        .as("状态未翻转 + 已 DOWN——既不打 WARN 也不打 strike INFO")
        .noneMatch(
            event ->
                event.getLevel() == Level.WARN
                    || (event.getLevel() == Level.INFO
                        && event.getFormattedMessage().contains("[agent-registry]")));
  }

  @Test
  void heartbeat_thresholdOneFlipsOnFirstStrike() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHeartbeatUnhealthyStrikes(1);
    AgentRegistryFacade facade = facade(properties);
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 0)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(false),
            any(Instant.class),
            anyString(),
            eq(1),
            eq(true),
            eq(0));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage()).contains("probeFailures=1 (threshold 1)");
            });
  }

  @Test
  void heartbeat_dropsBeatWhenConcurrentFlipSupersedesReadState() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 1)));

    when(instanceService.updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            anyBoolean(),
            any(Instant.class),
            anyString(),
            anyInt(),
            eq(true),
            eq(1)))
        .thenReturn(0);

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(true),
            any(Instant.class),
            anyString(),
            eq(2),
            eq(true),
            eq(1));
    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] heartbeat superseded by concurrent state change")
                  .contains("instance=postgresql/pg-1")
                  .contains("readState=(healthy=true, probeFailures=1)");
            })
        .noneMatch(
            event ->
                event.getFormattedMessage().contains("probe strike")
                    || event.getFormattedMessage().contains("marked unhealthy by heartbeat")
                    || event.getFormattedMessage().contains("marked healthy by heartbeat"));

    verify(instanceService, never()).reconcileHeartbeatContexts( anyString(), anyString(), any());

  }

  @Test
  void heartbeat_persistsGaugesEvenWhenGuardMisses() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 1)));

    when(instanceService.updateAgentInstanceHealthGuarded(
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            any(Instant.class),
            anyString(),
            anyInt(),
            anyBoolean(),
            anyInt()))
        .thenReturn(0);

    facade.heartbeatInTransaction(
        "agent-a", heartbeatRequest("pg-1", false, Map.of("connections", 42L)).instances());

    verify(instanceService)
        .updateAgentInstanceGauges(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), eq(Map.of("connections", 42L)));

    verify(instanceService, never()).reconcileHeartbeatContexts( anyString(), anyString(), any());

    assertThat(facadeLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.WARN);
              assertThat(event.getFormattedMessage())
                  .contains("[agent-registry] heartbeat superseded by concurrent state change");
            });
  }

  @Test
  void heartbeat_forwardsGaugesOnAppliedBeat() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 0)));

    facade.heartbeatInTransaction(
        "agent-a", heartbeatRequest("pg-1", true, Map.of("connections", 7L)).instances());

    verify(instanceService)
        .updateAgentInstanceGauges(
            eq("postgresql"), eq("pg-1"), eq("agent-a"), eq(Map.of("connections", 7L)));
  }

  @Test
  void heartbeat_forwardsProbeDetailToGuardedWrite() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    facade.heartbeatInTransaction(
        "agent-a",
        heartbeatRequest("pg-1", false, null, "SELECT 1 failed: Connection refused").instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(false),
            any(Instant.class),
            eq("agent report: SELECT 1 failed: Connection refused"),
            eq(3),
            eq(true),
            eq(2));
  }

  @Test
  void heartbeat_nullDetailFallsBackToBooleanEcho() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    facade.heartbeatInTransaction("agent-a", heartbeatRequest("pg-1", false).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(false),
            any(Instant.class),
            eq("agent report: healthy=false"),
            eq(3),
            eq(true),
            eq(2));
  }

  @Test
  void heartbeat_truncatesOversizedDetailToColumnWidth() {
    AgentRegistryFacade facade = facade();
    when(instanceService.findInstance("postgresql", "pg-1"))
        .thenReturn(Optional.of(instanceRow(true, 2)));

    String oversized = "x".repeat(300);

    facade.heartbeatInTransaction(
        "agent-a", heartbeatRequest("pg-1", false, null, oversized).instances());

    verify(instanceService)
        .updateAgentInstanceHealthGuarded(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(false),
            any(Instant.class),
            argThat(
                detail ->
                    detail.length() == 256
                        && detail.startsWith("agent report: x")
                        && detail.endsWith("...")),
            eq(3),
            eq(true),
            eq(2));
  }

  private static InstanceEntity instanceRow(boolean healthy, int probeFailures) {
    InstanceEntity instance = new InstanceEntity();
    instance.setCategory("postgresql");
    instance.setName("pg-1");
    instance.setAgentId("agent-a");
    instance.setHealthy(healthy);
    instance.setProbeFailures(probeFailures);
    return instance;
  }

  private static AgentMessages.HeartbeatRequest heartbeatRequest(String name, boolean healthy) {
    return heartbeatRequest(name, healthy, null);
  }

  private static AgentMessages.HeartbeatRequest heartbeatRequest(
      String name, boolean healthy, Map<String, Long> gauges) {
    return heartbeatRequest(name, healthy, gauges, null);
  }

  private static AgentMessages.HeartbeatRequest heartbeatRequest(
      String name, boolean healthy, Map<String, Long> gauges, String detail) {
    return new AgentMessages.HeartbeatRequest(
        List.of(
            new AgentMessages.HeartbeatRequest.AgentInstanceHealth(
                name, "postgresql", healthy, null, gauges, detail)));
  }

  @Test
  void isAgentIdentityValid_agentAndRootAccountsPass() {
    AgentRegistryFacade facade = facade();
    UserEntity agent = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.findAccount("agent-a")).thenReturn(Optional.of(agent));
    UserEntity root = new UserEntity();
    root.setUsername("root");
    root.setRole(com.wxcount.kailash.sdk.auth.UserRole.ROOT);
    when(userManagementService.findAccount("root")).thenReturn(Optional.of(root));

    assertThat(facade.isAgentIdentityValid(principalOf("agent-a", UserRole.AGENT))).isTrue();
    assertThat(facade.isAgentIdentityValid(principalOf("root", UserRole.ROOT))).isTrue();
  }

  @Test
  void isAgentIdentityValid_deletedOrDemotedAccountFails() {
    AgentRegistryFacade facade = facade();
    when(userManagementService.findAccount("ghost")).thenReturn(Optional.empty());
    UserEntity demoted = agentAccount("agent-b", "PROVIDER", null);
    demoted.setRole(UserRole.USER);
    when(userManagementService.findAccount("agent-b")).thenReturn(Optional.of(demoted));

    assertThat(facade.isAgentIdentityValid(principalOf("ghost", UserRole.AGENT))).isFalse();
    assertThat(facade.isAgentIdentityValid(principalOf("agent-b", UserRole.AGENT))).isFalse();
  }

  @Test
  void isAgentIdentityValid_roleDriftWithinAdmittedSetPasses() {
    AgentRegistryFacade facade = facade();
    UserEntity nowRoot = agentAccount("agent-c", "PROVIDER", null);
    nowRoot.setRole(UserRole.ROOT);
    when(userManagementService.findAccount("agent-c")).thenReturn(Optional.of(nowRoot));

    assertThat(facade.isAgentIdentityValid(principalOf("agent-c", UserRole.AGENT))).isTrue();
  }

  private static com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser principalOf(
      String username, UserRole role) {
    return new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser("u", username, role, null);
  }

  @Test
  void applyAgentDown_noopForUnknownAgent() {
    AgentRegistryFacade facade = facade();
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.empty());

    facade.applyAgentDown("agent-a", "ws closed: 1000");

    verify(instanceService, never()).listAgentInstances( anyString());
    verify(auditService, never()).record( any());

  }

  @Test
  void applyAgentDown_noopWhenNothingHealthyToFlip() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(120));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity down = new InstanceEntity();
    down.setCategory("postgresql");
    down.setName("pg-1");
    down.setAgentId("agent-a");
    down.setHealthy(false);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(down));

    facade.applyAgentDown("agent-a", "ws closed: 1001");

    verify(instanceService, never()).updateAgentInstanceHealth( anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyBoolean(), any(Instant.class), anyString(), org.mockito.ArgumentMatchers.anyInt());
    verify(auditService, never()).record( any());

  }

  @Test
  void applyAgentDown_writesZeroProbeFailures() {
    AgentRegistryFacade facade = facade();
    AgentEntity agent = new AgentEntity();
    agent.setAgentId("agent-a");
    agent.setLastHeartbeatAt(Instant.now().minusSeconds(30));
    when(agentRegistryService.findAgent("agent-a")).thenReturn(Optional.of(agent));
    InstanceEntity up = new InstanceEntity();
    up.setCategory("postgresql");
    up.setName("pg-1");
    up.setAgentId("agent-a");
    up.setHealthy(true);
    up.setProbeFailures(2);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(up));

    facade.applyAgentDown("agent-a", "ws closed: 1006");

    verify(instanceService)
        .updateAgentInstanceHealth(
            eq("postgresql"),
            eq("pg-1"),
            eq("agent-a"),
            eq(false),
            any(Instant.class),
            argThat(detail -> detail.contains("agent down") && detail.contains("1006")),
            eq(0));
  }

  @Test
  void register_afterDownAuditsAgentRecovery() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.requireByUsername("agent-a")).thenReturn(account);
    InstanceEntity staleMarked = new InstanceEntity();
    staleMarked.setCategory("postgresql");
    staleMarked.setName("pg-1");
    staleMarked.setAgentId("agent-a");
    staleMarked.setHealthy(false);
    when(instanceService.listStaleMarkedAgentInstances()).thenReturn(List.of(staleMarked));
    InstanceEntity restored = new InstanceEntity();
    restored.setCategory("postgresql");
    restored.setName("pg-1");
    restored.setAgentId("agent-a");
    restored.setHealthy(true);
    when(instanceService.listAgentInstances("agent-a")).thenReturn(List.of(restored));

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", null, "pg:5432", null, 10, null, null, null)));

    facade.register(
        new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
            "u", "agent-a", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
        request);

    verify(auditService)
        .record(
            org.mockito.ArgumentMatchers.argThat(
                record -> record.eventType() == AuditEventType.AGENT_UP));
  }

  @Test
  void register_rejectsAccountWithoutPool() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-relay", null, null);
    when(userManagementService.requireByUsername("agent-relay")).thenReturn(account);

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", "16", "pg:5432", null, 10, null, null, null)));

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

    AgentMessages.RegisterRequest request =
        new AgentMessages.RegisterRequest(
            List.of(
                new AgentMessages.RegisterRequest.AgentInstanceSpec(
                    "pg-1", "postgresql", "16", "pg:5432", null, 10, "site-main", null, null)));

    assertThatThrownBy(
            () ->
                facade.register(
                    new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
                        "u", "agent-ten", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null),
                    request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("carries no tenant");
  }

  @Test
  void register_replacesFullSet() {
    AgentRegistryFacade facade = facadeForReplacement();
    when(instanceService.listAgentInstances("agent-a"))
        .thenReturn(List.of(agentRow("pg-a"), agentRow("pg-b")));

    facade.register(agentPrincipal(), requestOf(spec("pg-a"), spec("pg-c")));

    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-a"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull());
    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-c"),
            isNull(),
            anyString(),
            isNull(),
            eq(10),
            isNull(),
            eq("agent-a"),
            isNull(),
            isNull());
    verify(instanceService).retireUnreportedInstance("postgresql", "pg-b", "agent-a");
    verify(instanceService, never()).retireUnreportedInstance("postgresql", "pg-a", "agent-a");
    verify(instanceService, never()).retireUnreportedInstance("postgresql", "pg-c", "agent-a");
  }

  @Test
  void register_refusesWhenRemovedInstanceHasActiveSlot() {
    AgentRegistryFacade facade = facadeForReplacement();
    when(instanceService.listAgentInstances("agent-a"))
        .thenReturn(List.of(agentRow("pg-a"), agentRow("pg-b")));
    org.mockito.Mockito.doThrow(
            new ConflictException(
                SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS,
                "instance postgresql/pg-b has 2 active slots"))
        .when(instanceService)
        .retireUnreportedInstance("postgresql", "pg-b", "agent-a");

    assertThatThrownBy(
            () -> facade.register(agentPrincipal(), requestOf(spec("pg-a"), spec("pg-c"))))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("pg-b")
        .hasMessageContaining("active slots");
  }

  @Test
  void register_passesSupportedVersionsToPersistence() {
    AgentRegistryFacade facade = facadeForReplacement();
    AgentMessages.RegisterRequest.AgentInstanceSpec spec =
        new AgentMessages.RegisterRequest.AgentInstanceSpec(
            "pg-a", "postgresql", "17", "pg:5432", null, 10, null, null, List.of("17", "16"));

    facade.register(agentPrincipal(), requestOf(spec));

    verify(instanceService)
        .persistAgentInstance(
            eq("postgresql"),
            eq("pg-a"),
            eq("17"),
            anyString(),
            isNull(),
            eq(10),
            argThat((java.util.List<String> versions) -> List.of("17", "16").equals(versions)),
            eq("agent-a"),
            isNull(),
            isNull());
  }

  private AgentRegistryFacade facadeForReplacement() {
    AgentRegistryFacade facade = facade();
    UserEntity account = agentAccount("agent-a", "PROVIDER", null);
    when(userManagementService.requireByUsername("agent-a")).thenReturn(account);
    return facade;
  }

  private static com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser agentPrincipal() {
    return new com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser(
        "u", "agent-a", com.wxcount.kailash.sdk.auth.UserRole.AGENT, null);
  }

  private static AgentMessages.RegisterRequest.AgentInstanceSpec spec(String name) {
    return new AgentMessages.RegisterRequest.AgentInstanceSpec(
        name, "postgresql", null, "pg-" + name + ":5432", null, 10, null, null, null);
  }

  private static AgentMessages.RegisterRequest requestOf(
      AgentMessages.RegisterRequest.AgentInstanceSpec... specs) {
    return new AgentMessages.RegisterRequest(List.of(specs));
  }

  private static InstanceEntity agentRow(String name) {
    InstanceEntity row = new InstanceEntity();
    row.setCategory("postgresql");
    row.setName(name);
    row.setAgentId("agent-a");
    return row;
  }
}
