package com.logistics.logistics.shared.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.jdbc.UnsupportedDataSourcePropertyException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

import com.zaxxer.hikari.HikariDataSource;

/**
 * O Flyway conecta com o dono das tabelas (ADR 0010). Sem {@code spring.flyway.url}, o Spring Boot tenta derivar
 * essa conexão do DataSource da aplicação, que é um {@link TenantAwareDataSource} e não pode ser derivado: a
 * aplicação não sobe. Por isso todo perfil que define {@code spring.flyway.user} define também a URL.
 */
class FlywayOwnerConnectionTest {

  // @req TEN-017
  @Test
  void theApplicationDataSourceCannotBeDerivedForFlyway() {
    TenantAwareDataSource wrapped = new TenantAwareDataSource(new HikariDataSource());

    assertThatThrownBy(() -> DataSourceBuilder.derivedFrom(wrapped).type(SimpleDriverDataSource.class)
            .username("dono").build())
        .isInstanceOf(UnsupportedDataSourcePropertyException.class)
        .hasMessageContaining("url");
  }

  // @req TEN-017
  @ParameterizedTest
  @ValueSource(strings = {"application-dev.properties", "application-prod.properties"})
  void profilesWithAFlywayOwnerAlsoGiveItsUrl(String file) throws IOException {
    Properties properties = PropertiesLoaderUtils.loadProperties(new ClassPathResource(file));

    assertThat(properties).containsKey("spring.flyway.user");
    assertThat(properties.getProperty("spring.flyway.url")).isEqualTo("${spring.datasource.url}");
  }
}
