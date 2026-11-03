/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.kailash.agent.execute.AgentDataplaneClient;
import com.wxcount.kailash.agent.execute.AgentOperationExecutor;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Configuration
@EnableConfigurationProperties(AgentInstanceProperties.class)
public class AgentBeanConfiguration {

  @Bean
  AgentSpecModules agentSpecModules() {
    return new AgentSpecModules();
  }

  @Bean
  JsonMapperBuilderCustomizer agentSpecSubtypeRegistrar(AgentSpecModules specModules) {
    return builder -> {
      for (SpecModule module : specModules.data()) {
        builder.registerSubtypes(module.slotSpecType());
        Class<? extends SeedSpec> seedType = module.seedSpecType();
        if (seedType != null) {
          builder.registerSubtypes(seedType);
        }
      }
    };
  }

  @Bean
  LocalAgentInstanceCatalog localAgentInstanceCatalog(AgentInstanceProperties properties) {
    return new LocalAgentInstanceCatalog(properties);
  }

  @Bean
  SnapshotStore snapshotStore(AgentInstanceProperties properties) {
    return new FileSystemSnapshotStore(
        properties.getSnapshot().getDir(), properties.getSnapshot().getMaxBytes());
  }

  @Bean
  AgentDriverRegistry agentDriverRegistry(List<SlotDriver> driverBeans) {
    AgentDriverRegistry registry = new AgentDriverRegistry(driverBeans);
    log.info("[kailash-agent] drivers loaded: {}", registry.categories());
    return registry;
  }

  @Bean
  AgentDataplaneClient agentDataplaneClient(AgentInstanceProperties properties) {
    return new AgentDataplaneClient(
        properties.getControlPlaneUrl(),
        properties.getUsername(),
        properties.getPassword(),
        properties.getControlPlaneTimeout());
  }

  @Bean
  AgentOperationExecutor agentOperationExecutor(
      AgentDataplaneClient client,
      LocalAgentInstanceCatalog catalog,
      AgentDriverRegistry registry,
      AgentSpecModules specModules,
      SnapshotStore snapshotStore,
      ObjectMapper objectMapper,
      AgentInstanceProperties properties) {
    return new AgentOperationExecutor(
        client,
        catalog,
        registry,
        specModules,
        snapshotStore,
        objectMapper,
        properties.getPollWaitSeconds(),
        duration -> {
          try {
            Thread.sleep(duration.toMillis());
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
  }
}
