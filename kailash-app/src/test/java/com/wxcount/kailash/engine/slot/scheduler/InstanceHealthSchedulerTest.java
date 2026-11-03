/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.kailash.engine.slot.InstancePoolProperties;
import com.wxcount.kailash.engine.slot.facade.InstanceFacade;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class InstanceHealthSchedulerTest {

  @Mock private InstanceFacade instanceFacade;

  @Mock private ScheduledTaskRegistrar taskRegistrar;

  private InstancePoolProperties properties;

  private InstanceHealthScheduler scheduler;

  private Logger schedulerLogger;

  private ListAppender<ILoggingEvent> schedulerLogEvents;

  @BeforeEach
  void setUp() {
    properties = new InstancePoolProperties();
    scheduler = new InstanceHealthScheduler(instanceFacade, properties);
    schedulerLogger = (Logger) LoggerFactory.getLogger(InstanceHealthScheduler.class);
    schedulerLogEvents = new ListAppender<>();
    schedulerLogEvents.start();
    schedulerLogger.addAppender(schedulerLogEvents);
  }

  @AfterEach
  void tearDown() {
    schedulerLogger.detachAppender(schedulerLogEvents);
  }

  @Test
  @DisplayName("sweepOnce delegates to facade.probeCycle (probe semantics live below the facade)")
  void sweepOnceDelegatesToFacadeProbeCycle() {
    scheduler.sweepOnce();

    verify(instanceFacade).probeCycle();
  }

  @Test
  @DisplayName("configureTasks registers a fixedDelay task with the configured probe interval")
  void configureTasksRegistersFixedDelayTaskWithProbeInterval() {
    Duration interval = Duration.ofSeconds(7);
    properties.setProbeInterval(interval);

    scheduler.configureTasks(taskRegistrar);

    verifyNoInteractions(instanceFacade);
    ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);
    verify(taskRegistrar).addFixedDelayTask(taskCaptor.capture(), eq(interval));

    taskCaptor.getValue().run();
    verify(instanceFacade).probeCycle();
  }

  @Test
  @DisplayName("onApplicationReady fires the first sweep immediately (no wait for the interval)")
  void onApplicationReadyTriggersFirstSweepImmediately() {
    scheduler.onApplicationReady();

    verify(instanceFacade).probeCycle();
  }

  @Test
  @DisplayName("round-level probeCycle failure: swallowed by sweepOnce and logged as error")
  void sweepOnceProbeCycleFailsSwallowsAndLogsError() {
    RuntimeException boom = new RuntimeException("meta db unreachable");
    doThrow(boom).when(instanceFacade).probeCycle();

    assertThatCode(scheduler::sweepOnce).doesNotThrowAnyException();
    verify(instanceFacade).probeCycle();

    assertThat(schedulerLogEvents.list)
        .anySatisfy(
            event -> {
              assertThat(event.getLevel()).isEqualTo(Level.ERROR);
              assertThat(event.getFormattedMessage())
                  .contains("[instance-pool] probe round failed");
              assertThat(event.getThrowableProxy().getClassName())
                  .isEqualTo(RuntimeException.class.getName());
            });
  }
}
