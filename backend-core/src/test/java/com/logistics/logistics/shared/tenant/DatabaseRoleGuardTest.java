package com.logistics.logistics.shared.tenant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/** A API só sobe com um usuário de banco sujeito à Row-Level Security (TEN-017, ADR 0010). Papéis sintéticos. */
class DatabaseRoleGuardTest {

  private static EmbeddedPostgres postgres;

  @BeforeAll
  static void setUp() throws Exception {
    postgres = EmbeddedPostgres.start();
    Flyway.configure().dataSource(postgres.getPostgresDatabase()).load().migrate();
    JdbcTemplate admin = new JdbcTemplate(postgres.getPostgresDatabase());
    admin.execute("CREATE ROLE guard_app LOGIN IN ROLE smartroute_app");
    admin.execute("CREATE ROLE guard_bypass NOLOGIN BYPASSRLS");
    admin.execute("CREATE ROLE guard_member_of_bypass LOGIN IN ROLE guard_bypass");
    admin.execute("CREATE ROLE guard_owner NOLOGIN");
    admin.execute("CREATE TABLE public.guard_rls (id int)");
    admin.execute("ALTER TABLE public.guard_rls ENABLE ROW LEVEL SECURITY");
    admin.execute("ALTER TABLE public.guard_rls OWNER TO guard_owner");
    admin.execute("CREATE ROLE guard_member_of_owner LOGIN NOINHERIT IN ROLE guard_owner");
  }

  @AfterAll
  static void stop() throws Exception {
    postgres.close();
  }

  private static DatabaseRoleGuard guardFor(String user) {
    return new DatabaseRoleGuard(postgres.getDatabase(user, "postgres"), true);
  }

  // @req TEN-017
  @Test
  void acceptsAMemberOfTheApplicationRole() {
    assertThatCode(() -> guardFor("guard_app").verify()).doesNotThrowAnyException();
  }

  // @req TEN-017
  @Test
  void refusesSuperuserAndBypassReachableThroughARole() {
    assertThatThrownBy(() -> guardFor("postgres").verify()).hasMessageContaining("BYPASSRLS");
    assertThatThrownBy(() -> guardFor("guard_member_of_bypass").verify()).hasMessageContaining("BYPASSRLS");
  }

  // @req TEN-017
  @Test
  void refusesMembersOfATableOwnerEvenWithoutInherit() {
    assertThatThrownBy(() -> guardFor("guard_member_of_owner").verify()).hasMessageContaining("dono");
  }

  // @req TEN-017
  @Test
  void canBeDisabledOnlyExplicitly() {
    assertThatCode(() -> new DatabaseRoleGuard(postgres.getPostgresDatabase(), false).verify())
        .doesNotThrowAnyException();
  }
}
