package com.logistics.logistics.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * PostgreSQL 15 (Testcontainers) com o arranjo de usuários de produção (ADR 0010): a API conecta como membro de
 * {@code smartroute_app}, sem BYPASSRLS, e o Flyway como dono das tabelas. Assim a Row-Level Security vale nos
 * testes de integração, e a guarda do papel de banco fica ligada.
 */
public final class AppUserPostgres {

  public static final String IMAGE = "postgres:15.10-alpine";
  static final String APP_USER = "smartroute_it";
  static final String APP_PASSWORD = "it-only-not-a-secret";

  private AppUserPostgres() {}

  public static PostgreSQLContainer<?> container() {
    return new PostgreSQLContainer<>(IMAGE).withInitScript("it-app-user.sql");
  }

  public static void register(DynamicPropertyRegistry registry, PostgreSQLContainer<?> postgres) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", () -> APP_USER);
    registry.add("spring.datasource.password", () -> APP_PASSWORD);
    registry.add("spring.flyway.url", postgres::getJdbcUrl);
    registry.add("spring.flyway.user", postgres::getUsername);
    registry.add("spring.flyway.password", postgres::getPassword);
    registry.add("app.security.require-rls-role", () -> "true");
  }
}
