package com.logistics.logistics.geocoding.application;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import com.logistics.logistics.geocoding.domain.GeoLocation;
import com.logistics.logistics.shared.application.CurrentTenantPort;

@Service
public class GeocodingService {

  private final GeocodingPort geocoding;
  private final CurrentTenantPort tenant;

  public GeocodingService(GeocodingPort geocoding, CurrentTenantPort tenant) {
    this.geocoding = geocoding;
    this.tenant = tenant;
  }

  /**
   * Resultados encontrados ficam em cache (ver spring.cache.*); buscas sem resultado não. A chave inclui a
   * transportadora, para que um acerto de cache não revele a outra o que já foi buscado (spec 005).
   */
  @Cacheable(cacheNames = "geocoding", key = "#root.target.cacheKey(#query)")
  public GeoLocation geocode(String query) {
    return geocoding.geocode(query.trim()).orElseThrow(() -> new LocationNotFoundException(query));
  }

  /** Chave do cache: transportadora e busca normalizada. Pública só para a expressão do {@code @Cacheable}. */
  public String cacheKey(String query) {
    return tenant.requireTenant() + ":" + query.trim().toLowerCase();
  }
}
