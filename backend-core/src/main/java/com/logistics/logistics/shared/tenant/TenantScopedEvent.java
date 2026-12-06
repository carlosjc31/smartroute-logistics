package com.logistics.logistics.shared.tenant;

import java.util.UUID;

/**
 * Evento de domínio que pertence a uma transportadora. Ouvintes ({@code @ApplicationModuleListener}) que recebem
 * um evento deste tipo rodam na transportadora dele (spec 005, TEN-019), pelo {@link TenantEventListenerAdvisor}.
 */
public interface TenantScopedEvent {
  UUID tenantId();
}
