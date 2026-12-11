package com.logistics.logistics.shared.tenant;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Transportadora (tenant) do trabalho em curso, por thread (spec 005, ADR 0010).
 *
 * <p>Preenchido antes de qualquer transação abrir: pelo interceptor das requisições, pelo aspecto dos ouvintes de
 * evento ou por {@link #runAs} em volta de uma chamada transacional. O {@code TenantAwareDataSource} lê este
 * contexto a cada conexão retirada do pool e grava a variável de sessão que a Row-Level Security usa. Sem
 * transportadora, as tabelas protegidas aparecem vazias (falha segura).
 */
public final class TenantContext {

  private record State(UUID tenantId, boolean platformScope) {}

  private static final ThreadLocal<State> CURRENT = new ThreadLocal<>();

  private TenantContext() {}

  /** Transportadora atual, se houver. */
  public static Optional<UUID> currentTenant() {
    State state = CURRENT.get();
    return state == null ? Optional.empty() : Optional.ofNullable(state.tenantId());
  }

  /** Verdadeiro nas operações da plataforma (cadastro de transportadoras), que não têm transportadora. */
  public static boolean isPlatformScope() {
    State state = CURRENT.get();
    return state != null && state.platformScope();
  }

  /** Define a transportadora da thread até {@link #clear()}. Use só em quem controla o fim (interceptor). */
  public static void set(UUID tenantId) {
    if (tenantId == null)
      throw new IllegalArgumentException("Transportadora é obrigatória");
    CURRENT.set(new State(tenantId, false));
  }

  /** Entra no escopo de plataforma (sem transportadora) até {@link #clear()}. */
  public static void enterPlatformScope() {
    CURRENT.set(new State(null, true));
  }

  public static void clear() {
    CURRENT.remove();
  }

  /**
   * Executa {@code work} na transportadora informada e restaura o contexto anterior. Chame em volta de um método
   * {@code @Transactional}, nunca dentro dele: a conexão sai do pool quando a transação abre (ADR 0010).
   */
  public static <T> T callAs(UUID tenantId, Supplier<T> work) {
    if (tenantId == null)
      throw new IllegalArgumentException("Transportadora é obrigatória");
    State previous = CURRENT.get();
    CURRENT.set(new State(tenantId, false));
    try {
      return work.get();
    } finally {
      restore(previous);
    }
  }

  /** Igual a {@link #callAs}, sem retorno. */
  public static void runAs(UUID tenantId, Runnable work) {
    callAs(tenantId, () -> {
      work.run();
      return null;
    });
  }

  private static void restore(State previous) {
    if (previous == null)
      CURRENT.remove();
    else
      CURRENT.set(previous);
  }
}
