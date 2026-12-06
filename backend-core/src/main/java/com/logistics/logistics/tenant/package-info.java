/**
 * Transportadoras (tenants): cadastro pela plataforma e validação da transportadora de cada requisição (spec 005,
 * ADR 0010). API pública: {@link com.logistics.logistics.tenant.TenantDirectory}. Dono do schema {@code tenant}.
 * Os outros módulos não dependem deste: leem a transportadora pela porta
 * {@link com.logistics.logistics.shared.application.CurrentTenantPort}.
 */
@ApplicationModule(displayName = "Transportadoras")
package com.logistics.logistics.tenant;

import org.springframework.modulith.ApplicationModule;
