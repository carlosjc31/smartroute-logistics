package com.logistics.logistics.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * Protege as migrations futuras (ADR 0010): toda tabela com {@code tenant_id} tem Row-Level Security e política, e a
 * aplicação não pode alterar nem apagar a auditoria. Uma tabela nova (frota, motoristas...) que esqueça a RLS
 * quebra este teste.
 */
class RlsCoverageTest {

  // @req TEN-017
  @Test
  void everyTenantTableHasRowLevelSecurityAndAuditIsAppendOnlyForTheApplication() throws Exception {
    try (EmbeddedPostgres postgres = EmbeddedPostgres.start()) {
      Flyway.configure().dataSource(postgres.getPostgresDatabase()).load().migrate();
      JdbcTemplate db = new JdbcTemplate(postgres.getPostgresDatabase());

      List<String> tenantTables = db.queryForList("""
          SELECT c.table_schema || '.' || c.table_name FROM information_schema.columns c
          JOIN information_schema.tables t USING (table_schema, table_name)
          WHERE c.column_name = 'tenant_id' AND t.table_type = 'BASE TABLE'""", String.class);
      assertThat(tenantTables).contains("trip.trips", "audit.audit_log");

      List<String> unprotected = db.queryForList("""
          SELECT n.nspname || '.' || c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
          WHERE n.nspname || '.' || c.relname = ANY (?)
            AND (NOT c.relrowsecurity
                 OR NOT EXISTS (SELECT 1 FROM pg_policies p WHERE p.schemaname = n.nspname AND p.tablename = c.relname))""",
          String.class, (Object) tenantTables.toArray(String[]::new));
      assertThat(unprotected).as("tabelas com tenant_id sem RLS ou sem política").isEmpty();

      List<String> auditWrites = db.queryForList("""
          SELECT c.relname || ':' || p.privilege FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
          CROSS JOIN (VALUES ('UPDATE'), ('DELETE'), ('TRUNCATE')) AS p(privilege)
          WHERE n.nspname = 'audit' AND c.relkind = 'r'
            AND has_table_privilege('smartroute_app', c.oid, p.privilege)""", String.class);
      assertThat(auditWrites).as("smartroute_app não altera a auditoria").isEmpty();

      Boolean appRoleIsSafe = db.queryForObject(
          "SELECT NOT rolsuper AND NOT rolbypassrls AND NOT rolcanlogin FROM pg_roles WHERE rolname = 'smartroute_app'",
          Boolean.class);
      assertThat(appRoleIsSafe).isTrue();
    }
  }
}
