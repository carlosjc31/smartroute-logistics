package com.logistics.logistics.shared.tenant;

import javax.sql.DataSource;

import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.lang.NonNull;

/**
 * Liga o contexto da transportadora ao banco e aos ouvintes de evento (ADR 0010): envolve todo {@link DataSource} no
 * {@link TenantAwareDataSource} e registra o {@link TenantEventListenerAdvisor}.
 */
@Configuration(proxyBeanMethods = false)
public class TenantDataSourceConfig {

  @Bean
  static BeanPostProcessor tenantAwareDataSourcePostProcessor() {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(@NonNull Object bean, @NonNull String beanName) {
        if (bean instanceof DataSource dataSource && !(bean instanceof TenantAwareDataSource))
          return new TenantAwareDataSource(dataSource);
        return bean;
      }
    };
  }

  /** Infraestrutura, como o advisor de transações: o auto-proxy do Spring o aplica sem AspectJ. */
  @Bean
  @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
  static TenantEventListenerAdvisor tenantEventListenerAdvisor() {
    return new TenantEventListenerAdvisor();
  }
}
