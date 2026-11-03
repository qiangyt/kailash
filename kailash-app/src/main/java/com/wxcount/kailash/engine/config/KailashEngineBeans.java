/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.kailash.engine.slot.InstancePoolProperties;
import com.wxcount.kailash.engine.slot.facade.InstanceFacade;
import com.wxcount.kailash.engine.slot.pool.InstanceCatalogAdapter;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.scheduler.InstanceHealthScheduler;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode;
import org.springframework.data.web.config.SpringDataWebSettings;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class KailashEngineBeans {

  public static final String KAILASH_META_JSON_INITIALIZER_BEAN = "kailashMetaJsonInitializer";

  @Bean
  SlotDriverRegistry slotDriverRegistry(List<SlotDriver> drivers) {
    return new SlotDriverRegistry(drivers);
  }

  @Bean
  InstanceCatalogAdapter instanceCatalogAdapter(InstanceRepository instanceRepository) {
    return new InstanceCatalogAdapter(instanceRepository);
  }

  @Bean
  InstanceHealthScheduler instanceHealthScheduler(
      InstanceFacade instanceFacade, InstancePoolProperties properties) {
    return new InstanceHealthScheduler(instanceFacade, properties);
  }

  @Bean
  SpringDataWebSettings springDataWebSettings() {
    return new SpringDataWebSettings(PageSerializationMode.VIA_DTO);
  }

  @Bean
  KailashMetaJsonInitializer kailashMetaJsonInitializer(ObjectMapper objectMapper) {
    return new KailashMetaJsonInitializer(objectMapper);
  }

  @Bean
  static BeanFactoryPostProcessor kailashMetaJsonInitializerBeforeJpa() {
    return beanFactory -> {
      for (String name :
          beanFactory.getBeanNamesForType(
              LocalContainerEntityManagerFactoryBean.class, false, false)) {

        BeanDefinition definition =
            beanFactory.getBeanDefinition(BeanFactoryUtils.transformedBeanName(name));
        String[] existing = definition.getDependsOn();
        if (existing == null) {
          definition.setDependsOn("kailashMetaJsonInitializer");
        } else if (!Arrays.asList(existing).contains("kailashMetaJsonInitializer")) {

          String[] merged = Arrays.copyOf(existing, existing.length + 1);
          merged[existing.length] = "kailashMetaJsonInitializer";
          definition.setDependsOn(merged);
        }
      }
    };
  }

  static final class KailashMetaJsonInitializer {

    KailashMetaJsonInitializer(ObjectMapper objectMapper) {
      KailashMetaJson.install(objectMapper);
    }
  }
}
