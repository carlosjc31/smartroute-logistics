package com.logistics.logistics.shared.application;

import java.util.UUID;

/** Transportadora (tenant) de quem executa o caso de uso (spec 005). Nunca vem do corpo da requisição. */
public interface CurrentTenantPort {

  /**
   * @return a transportadora atual
   * @throws TenantUnavailableException se não houver transportadora definida
   */
  UUID requireTenant();
}
