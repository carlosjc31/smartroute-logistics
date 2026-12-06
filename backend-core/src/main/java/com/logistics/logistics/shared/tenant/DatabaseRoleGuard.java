package com.logistics.logistics.shared.tenant;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Impede a API de subir com um usuário de banco que ignoraria a Row-Level Security (ADR 0010, TEN-017): superusuário,
 * {@code BYPASSRLS} (mesmo alcançado por um papel do qual é membro) ou dono, ou membro do dono, de uma tabela com
 * RLS. Consulta só o catálogo, sem nomes de tabela, e por isso vale para as tabelas das próximas etapas.
 *
 * <p>Roda depois das migrations. Só os testes com o banco embarcado (superusuário) a desligam, por
 * {@code app.security.require-rls-role=false}.
 */
@Component
public class DatabaseRoleGuard {

  static final String CHECK = """
      SELECT
        EXISTS (SELECT 1 FROM pg_roles r
                WHERE (r.rolsuper OR r.rolbypassrls) AND pg_has_role(current_user, r.oid, 'MEMBER')) AS bypasses,
        EXISTS (SELECT 1 FROM pg_class c
                WHERE c.relrowsecurity AND pg_has_role(current_user, c.relowner, 'MEMBER')) AS owns""";

  private final JdbcTemplate jdbc;
  private final boolean required;

  public DatabaseRoleGuard(DataSource dataSource, @Value("${app.security.require-rls-role:true}") boolean required) {
    this.jdbc = new JdbcTemplate(dataSource);
    this.required = required;
  }

  @EventListener(ApplicationStartedEvent.class)
  public void verify() {
    if (!required)
      return;
    jdbc.query(CHECK, rs -> {
      if (rs.getBoolean("bypasses"))
        throw new IllegalStateException("O usuário de banco da API é superusuário ou tem BYPASSRLS: a Row-Level "
            + "Security não valeria. Use um usuário membro de smartroute_app (docs/seguranca.md).");
      if (rs.getBoolean("owns"))
        throw new IllegalStateException("O usuário de banco da API é dono (ou membro do dono) de tabelas com "
            + "Row-Level Security: a RLS não valeria. Use um usuário membro de smartroute_app (docs/seguranca.md).");
    });
  }
}
