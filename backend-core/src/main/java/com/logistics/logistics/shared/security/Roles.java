package com.logistics.logistics.shared.security;

import java.util.Set;

/** Perfis do realm {@code smartroute} no Keycloak. */
public final class Roles {
  public static final String ADMIN = "ADMIN";
  public static final String DISPATCHER = "DISPATCHER";
  public static final String DRIVER = "DRIVER";
  public static final String CUSTOMER = "CUSTOMER";
  /** Cadastra transportadoras; não acessa viagens nem auditoria (spec 005, TEN-020, TEN-021). */
  public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";

  static final Set<String> ALL = Set.of(ADMIN, DISPATCHER, DRIVER, CUSTOMER, PLATFORM_ADMIN);

  private Roles() {}
}
