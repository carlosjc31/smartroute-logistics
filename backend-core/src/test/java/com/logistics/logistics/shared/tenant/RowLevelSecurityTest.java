package com.logistics.logistics.shared.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logistics.logistics.support.TestTenants;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * TEN-017: o banco isola as transportadoras mesmo sem filtro na consulta. Conecta como um usuário de login membro
 * de {@code smartroute_app} (o mesmo papel da aplicação), por um pool de uma conexão envolto no
 * {@link TenantAwareDataSource}: a conexão é sempre a mesma, o que também prova que ela não leva a transportadora
 * de um uso para o próximo.
 */
class RowLevelSecurityTest {

  private static final UUID A = TestTenants.A;
  private static final UUID B = TestTenants.B;

  private static EmbeddedPostgres postgres;
  private static HikariDataSource pool;
  private static JdbcTemplate owner;
  private static JdbcTemplate app;

  @BeforeAll
  static void migrateAndConnectAsApplication() throws Exception {
    postgres = EmbeddedPostgres.start();
    DataSource ownerDs = postgres.getPostgresDatabase();
    Flyway.configure().dataSource(ownerDs).load().migrate();
    owner = new JdbcTemplate(ownerDs);
    // Usuário sintético só deste teste (banco descartável)
    owner.execute("CREATE ROLE rls_test_app LOGIN PASSWORD 'rls-test-only' IN ROLE smartroute_app");

    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(postgres.getJdbcUrl("rls_test_app", "postgres"));
    config.setUsername("rls_test_app");
    config.setPassword("rls-test-only");
    config.setMaximumPoolSize(1);
    pool = new HikariDataSource(config);
    app = new JdbcTemplate(new TenantAwareDataSource(pool));

    insertTripAsOwner(A, "PENDING");
    insertTripAsOwner(A, "PENDING");
    insertTripAsOwner(B, "PENDING");
  }

  @AfterAll
  static void stop() throws Exception {
    pool.close();
    postgres.close();
  }

  @AfterEach
  void clearContext() {
    TenantContext.clear();
  }

  private static UUID insertTripAsOwner(UUID tenant, String status) {
    UUID id = UUID.randomUUID();
    owner.update("""
        INSERT INTO trip.trips (id, tenant_id, origin_lat, origin_lng, dest_lat, dest_lng, payload_weight, status,
          departure_time, created_at)
        VALUES (?, ?, -23.55, -46.63, -22.9, -43.17, 10, ?, now(), now())""", id, tenant, status);
    return id;
  }

  private static long countTrips() {
    return app.queryForObject("SELECT count(*) FROM trip.trips", Long.class);
  }

  private static long tripsOf(UUID tenant) {
    return owner.queryForObject("SELECT count(*) FROM trip.trips WHERE tenant_id = ?", Long.class, tenant);
  }

  // @req TEN-017
  @Test
  void withoutCarrierTheApplicationSeesNothing() {
    assertThat(countTrips()).isZero();
    assertThat(app.queryForObject("SELECT count(*) FROM audit.audit_log", Long.class)).isZero();
  }

  // @req TEN-017
  @Test
  void withCarrierOnlyItsRowsAppearAndNothingLeaksToTheNextUse() {
    long ofA = tripsOf(A);

    assertThat(TenantContext.callAs(A, RowLevelSecurityTest::countTrips)).isEqualTo(ofA);
    assertThat(TenantContext.callAs(B, RowLevelSecurityTest::countTrips)).isEqualTo(tripsOf(B));
    // Mesma conexão física (pool de 1), agora sem transportadora
    assertThat(countTrips()).isZero();
  }

  // @req TEN-017
  @Test
  void writesToAnotherCarrierAreRefusedOrAffectNothing() {
    UUID tripOfB = insertTripAsOwner(B, "PENDING");
    UUID tripOfA = insertTripAsOwner(A, "PENDING");

    TenantContext.runAs(A, () -> {
      assertThatThrownBy(() -> app.update("""
          INSERT INTO trip.trips (id, tenant_id, origin_lat, origin_lng, dest_lat, dest_lng, payload_weight, status,
            departure_time, created_at)
          VALUES (gen_random_uuid(), ?, 1, 1, 2, 2, 1, 'PENDING', now(), now())""", B))
          .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
      // UPDATE de linha de outra transportadora: invisível, nada muda
      assertThat(app.update("UPDATE trip.trips SET status = 'CANCELLED' WHERE id = ?", tripOfB)).isZero();
      // Mover a própria viagem para outra transportadora é recusado
      assertThatThrownBy(() -> app.update("UPDATE trip.trips SET tenant_id = ? WHERE id = ?", B, tripOfA))
          .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    });
    assertThat(owner.queryForObject("SELECT status FROM trip.trips WHERE id = ?", String.class, tripOfB))
        .isEqualTo("PENDING");
    assertThat(owner.queryForObject("SELECT tenant_id FROM trip.trips WHERE id = ?", UUID.class, tripOfA))
        .isEqualTo(A);
  }

  // @req TEN-017
  @Test
  void auditIsAppendOnlyAndIsolatedForTheApplication() {
    UUID entity = UUID.randomUUID();
    TenantContext.runAs(A, () -> {
      app.update("""
          INSERT INTO audit.audit_log (id, tenant_id, occurred_at, actor, action, entity_type, entity_id, after_state)
          VALUES (gen_random_uuid(), ?, now(), 'ana', 'TRIP_CREATED', 'TRIP', ?, '{}')""", A, entity);
      assertThatThrownBy(() -> app.update("""
          INSERT INTO audit.audit_log (id, tenant_id, occurred_at, actor, action, entity_type, entity_id, after_state)
          VALUES (gen_random_uuid(), ?, now(), 'ana', 'TRIP_CREATED', 'TRIP', ?, '{}')""", B, entity))
          .isInstanceOf(DataAccessException.class);
      assertThatThrownBy(() -> app.update("DELETE FROM audit.audit_log WHERE entity_id = ?", entity))
          .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");
    });
    assertThat(TenantContext.callAs(B, () ->
        app.queryForObject("SELECT count(*) FROM audit.audit_log WHERE entity_id = ?", Long.class, entity))).isZero();
  }

  // @req TEN-017, TEN-022
  @Test
  void platformScopeWritesOnlyTheChangedCarriersAuditAndReadsNothing() {
    UUID carrier = UUID.randomUUID();
    TenantContext.enterPlatformScope();
    try {
      app.update("""
          INSERT INTO audit.audit_log (id, tenant_id, occurred_at, actor, action, entity_type, entity_id, after_state)
          VALUES (gen_random_uuid(), ?, now(), 'plataforma', 'CARRIER_CREATED', 'CARRIER', ?, '{}')""",
          carrier, carrier);
      // Outra entidade, ou outra transportadora, é recusada mesmo no escopo de plataforma
      assertThatThrownBy(() -> app.update("""
          INSERT INTO audit.audit_log (id, tenant_id, occurred_at, actor, action, entity_type, entity_id, after_state)
          VALUES (gen_random_uuid(), ?, now(), 'plataforma', 'TRIP_CREATED', 'TRIP', ?, '{}')""", A, A))
          .isInstanceOf(DataAccessException.class);
      assertThatThrownBy(() -> app.update("""
          INSERT INTO audit.audit_log (id, tenant_id, occurred_at, actor, action, entity_type, entity_id, after_state)
          VALUES (gen_random_uuid(), ?, now(), 'plataforma', 'CARRIER_CREATED', 'CARRIER', ?, '{}')""",
          A, carrier)).isInstanceOf(DataAccessException.class);
      assertThat(app.queryForObject("SELECT count(*) FROM audit.audit_log", Long.class)).isZero();
      assertThat(countTrips()).isZero();
    } finally {
      TenantContext.clear();
    }
    assertThat(owner.queryForObject("SELECT tenant_id FROM audit.audit_log WHERE entity_id = ?", UUID.class, carrier))
        .isEqualTo(carrier);
  }
}
