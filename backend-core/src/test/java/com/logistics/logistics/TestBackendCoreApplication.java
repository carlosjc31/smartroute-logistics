package com.logistics.logistics;

import java.io.IOException;

import javax.sql.DataSource;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.flyway.FlywayDataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * Sobe o backend localmente com um PostgreSQL embarcado, sem Docker:
 * {@code ./mvnw spring-boot:test-run}. Os dados somem ao encerrar.
 *
 * <p>Mesmo arranjo de usuários de produção (ADR 0010): o Flyway roda como dono das tabelas e a API como membro de
 * {@code smartroute_app}, sem BYPASSRLS, com a guarda do papel de banco ligada.
 */
public class TestBackendCoreApplication {

  public static void main(String[] args) {
    String[] withGuard = new String[args.length + 1];
    withGuard[0] = "--app.security.require-rls-role=true";
    System.arraycopy(args, 0, withGuard, 1, args.length);
    SpringApplication.from(BackendCoreApplication::main).with(EmbeddedPostgresConfig.class).run(withGuard);
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class EmbeddedPostgresConfig {

    static final String LOCAL_APP_USER = "smartroute_local";

    @Bean(destroyMethod = "close")
    EmbeddedPostgres embeddedPostgres() throws IOException {
      return EmbeddedPostgres.start();
    }

    @Bean
    @FlywayDataSource
    DataSource flywayDataSource(EmbeddedPostgres postgres) {
      return postgres.getPostgresDatabase();
    }

    @Bean
    @Primary
    DataSource dataSource(EmbeddedPostgres postgres) {
      // Banco descartável e só local: o usuário da API entra sem senha (autenticação trust do embarcado)
      JdbcTemplate owner = new JdbcTemplate(postgres.getPostgresDatabase());
      owner.execute("CREATE ROLE smartroute_app NOLOGIN NOSUPERUSER NOBYPASSRLS");
      owner.execute("CREATE ROLE " + LOCAL_APP_USER + " LOGIN IN ROLE smartroute_app");
      return postgres.getDatabase(LOCAL_APP_USER, "postgres");
    }
  }
}
