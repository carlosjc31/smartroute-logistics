package com.logistics.logistics.shared.tenant;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.logistics.logistics.shared.application.CurrentTenantPort;
import com.logistics.logistics.shared.application.TenantUnavailableException;

@Component
public class TenantContextAdapter implements CurrentTenantPort {

  @Override
  public UUID requireTenant() {
    return TenantContext.currentTenant().orElseThrow(TenantUnavailableException::new);
  }
}
