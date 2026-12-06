package com.logistics.logistics.tenant;

import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.logistics.logistics.tenant.application.CarrierRepositoryPort;
import com.logistics.logistics.tenant.domain.Carrier;

/**
 * API pública do módulo: diz se uma transportadora existe e está ativa (TEN-011). O resultado fica em cache por
 * {@code app.tenant.status-cache-ttl} (30 s): uma desativação feita em qualquer instância vale em todas em menos
 * de 60 s (TEN-012), e a instância que fez a mudança invalida a entrada na hora.
 */
@Service
public class TenantDirectory {

  private final CarrierRepositoryPort carriers;
  private final Cache<UUID, Boolean> active;

  @Autowired
  public TenantDirectory(CarrierRepositoryPort carriers, @Value("${app.tenant.status-cache-ttl:30s}") Duration ttl) {
    this(carriers, ttl, Ticker.systemTicker());
  }

  TenantDirectory(CarrierRepositoryPort carriers, Duration ttl, Ticker ticker) {
    this.carriers = carriers;
    this.active = Caffeine.newBuilder().expireAfterWrite(ttl).ticker(ticker).maximumSize(10_000).build();
  }

  /** Verdadeiro só se a transportadora existir e estiver ACTIVE. */
  public boolean isActive(UUID carrierId) {
    if (carrierId == null)
      return false;
    return active.get(carrierId, id -> carriers.findById(id).map(Carrier::isActive).orElse(false));
  }

  /** Descarta o status em cache desta instância (chamado quando a transportadora muda). */
  public void invalidate(UUID carrierId) {
    active.invalidate(carrierId);
  }
}
