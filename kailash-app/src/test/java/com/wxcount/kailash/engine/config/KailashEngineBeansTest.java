/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.GenericBeanDefinition;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

import static org.assertj.core.api.Assertions.assertThat;

class KailashEngineBeansTest {

  private static DefaultListableBeanFactory beanFactoryWithEmf(GenericBeanDefinition emf) {
    DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
    beanFactory.registerBeanDefinition("entityManagerFactory", emf);
    return beanFactory;
  }

  private static GenericBeanDefinition emfDefinition() {
    GenericBeanDefinition definition = new GenericBeanDefinition();
    definition.setBeanClass(LocalContainerEntityManagerFactoryBean.class);
    return definition;
  }

  @Test
  void emfWithoutDependsOn_getsInitializer() {
    GenericBeanDefinition emf = emfDefinition();
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa()
        .postProcessBeanFactory(beanFactoryWithEmf(emf));
    assertThat(emf.getDependsOn()).containsExactly("kailashMetaJsonInitializer");
  }

  @Test
  void emfWithExistingDependsOn_appendsKeepingFlyway() {

    GenericBeanDefinition emf = emfDefinition();
    emf.setDependsOn("flywayInitializer");
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa()
        .postProcessBeanFactory(beanFactoryWithEmf(emf));
    assertThat(emf.getDependsOn())
        .containsExactly("flywayInitializer", "kailashMetaJsonInitializer");
  }

  @Test
  void emfAlreadyDependingOnInitializer_staysIdempotent() {
    GenericBeanDefinition emf = emfDefinition();
    emf.setDependsOn("kailashMetaJsonInitializer");
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa()
        .postProcessBeanFactory(beanFactoryWithEmf(emf));
    assertThat(emf.getDependsOn()).containsExactly("kailashMetaJsonInitializer");
  }

  @Test
  void nonEmfDefinitions_untouched() {
    GenericBeanDefinition emf = emfDefinition();
    DefaultListableBeanFactory beanFactory = beanFactoryWithEmf(emf);
    GenericBeanDefinition other = new GenericBeanDefinition();
    other.setBeanClass(String.class);
    beanFactory.registerBeanDefinition("someOtherBean", other);
    KailashEngineBeans.kailashMetaJsonInitializerBeforeJpa().postProcessBeanFactory(beanFactory);
    assertThat(emf.getDependsOn()).containsExactly("kailashMetaJsonInitializer");
    assertThat(other.getDependsOn()).isNull();
  }
}
