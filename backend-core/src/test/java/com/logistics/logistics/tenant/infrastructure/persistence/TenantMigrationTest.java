package com.logistics.logistics.tenant.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * TEN-005: um banco com dados da fase anterior (até a V5) migra para o multi-tenant sem perder nada. Todas as
 * viagens e todos os registros de auditoria ficam com a transportadora inicial, o conteúdo da auditoria não muda e
 * a proteção de TRIP-012 continua ativa.
 */
class TenantMigrationTest {

  private static final String INITIAL = "00000000-0000-4000-8000-000000000001";

  // @req TEN-005
  @Test
  void existingTripsAndAuditGoToTheInitialCarrierWithoutChanges() throws Exception {
    try (EmbeddedPostgres postgres = EmbeddedPostgres.start()) {
      DataSource dataSource = postgres.getPostgresDatabase();
      JdbcTemplate jdbc = new JdbcTemplate(dataSource);
      Flyway.configure().dataSource(dataSource).target("5").load().migrate();
      for (int i = 0; i < 42; i++)
        jdbc.update("""
            INSERT INTO trip.trips (id, origin_lat, origin_lng, dest_lat, dest_lng, payload_weight, status,
              departure_time, created_at)
            VALUES (gen_random_uuid(), -23.55, -46.63, -22.9, -43.17, 10, 'PENDING', now(), now())""");
      for (int i = 0; i < 97; i++)
        jdbc.update("""
            INSERT INTO audit.audit_log (id, occurred_at, actor, action, entity_type, entity_id, after_state)
            VALUES (gen_random_uuid(), now(), 'ana.despacho', 'TRIP_CREATED', 'TRIP', gen_random_uuid(),
              '{"status": "PENDING"}')""");
      List<Map<String, Object>> auditBefore = jdbc.queryForList(
          "SELECT id, occurred_at, actor, action, entity_type, entity_id, after_state::text FROM audit.audit_log ORDER BY id");

      Flyway.configure().dataSource(dataSource).load().migrate();

      assertThat(jdbc.queryForObject("SELECT count(*) FROM trip.trips", Long.class)).isEqualTo(42);
      assertThat(jdbc.queryForObject("SELECT count(*) FROM audit.audit_log", Long.class)).isEqualTo(97);
      assertThat(jdbc.queryForList("SELECT DISTINCT tenant_id::text FROM trip.trips", String.class))
          .containsExactly(INITIAL);
      assertThat(jdbc.queryForList("SELECT DISTINCT tenant_id::text FROM audit.audit_log", String.class))
          .containsExactly(INITIAL);
      assertThat(jdbc.queryForList(
          "SELECT id, occurred_at, actor, action, entity_type, entity_id, after_state::text FROM audit.audit_log ORDER BY id"))
          .isEqualTo(auditBefore);
      assertThat(jdbc.queryForObject("SELECT name FROM tenant.carriers WHERE id = ?::uuid", String.class, INITIAL))
          .isEqualTo("Transportadora inicial");
      // Sem valor padrão: linha nova precisa dizer de qual transportadora é
      assertThat(jdbc.queryForObject("""
          SELECT count(*) FROM information_schema.columns
          WHERE table_schema IN ('trip', 'audit') AND column_name = 'tenant_id' AND column_default IS NULL
            AND is_nullable = 'NO'""", Long.class)).isEqualTo(2);
      // TRIP-012 continua valendo depois da migração
      assertThatThrownBy(() -> jdbc.update("UPDATE audit.audit_log SET actor = 'mallory'"))
          .hasRootCauseInstanceOf(SQLException.class).hasMessageContaining("somente inserção");
      assertThatThrownBy(() -> jdbc.update("DELETE FROM audit.audit_log"))
          .hasMessageContaining("somente inserção");
    }
  }
}
