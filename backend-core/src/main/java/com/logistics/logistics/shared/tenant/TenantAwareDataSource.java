package com.logistics.logistics.shared.tenant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.lang.NonNull;

/**
 * Grava a transportadora do {@link TenantContext} na sessão do PostgreSQL a cada conexão retirada do pool
 * ({@code app.tenant_id} e {@code app.platform_scope}), que as políticas de Row-Level Security leem (ADR 0010).
 *
 * <p>Os dois valores são sempre sobrescritos, inclusive com vazio: uma conexão devolvida ao pool nunca leva a
 * transportadora de uma requisição para a próxima. Como a conexão sai do pool quando a transação abre, o contexto
 * precisa estar definido antes dela.
 */
public class TenantAwareDataSource extends DelegatingDataSource {

  static final String SET_SESSION = "SELECT set_config('app.tenant_id', ?, false), set_config('app.platform_scope', ?, false)";

  public TenantAwareDataSource(DataSource target) {
    super(target);
  }

  @Override
  @NonNull
  public Connection getConnection() throws SQLException {
    return bind(super.getConnection());
  }

  @Override
  @NonNull
  public Connection getConnection(@NonNull String username, @NonNull String password) throws SQLException {
    return bind(super.getConnection(username, password));
  }

  private static Connection bind(Connection connection) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(SET_SESSION)) {
      statement.setString(1, TenantContext.currentTenant().map(Object::toString).orElse(""));
      statement.setString(2, TenantContext.isPlatformScope() ? "on" : "");
      statement.execute();
      return connection;
    } catch (SQLException | RuntimeException e) {
      connection.close();
      throw e;
    }
  }
}
