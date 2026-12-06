package com.logistics.logistics.audit;

public enum AuditAction {
  TRIP_CREATED,
  TRIP_STATUS_CHANGED,
  /** Spec 005 (TEN-022): cadastro de transportadora pela plataforma. Sem rota de leitura nesta etapa. */
  CARRIER_CREATED,
  CARRIER_STATUS_CHANGED
}
