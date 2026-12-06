package com.logistics.logistics.audit;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.logistics.logistics.audit.application.AuditLogPort;
import com.logistics.logistics.shared.application.CurrentActorPort;
import com.logistics.logistics.shared.application.CurrentTenantPort;
import com.logistics.logistics.shared.application.PageResult;

/**
 * API pública do módulo de auditoria. Os outros módulos chamam {@link #record} dentro da transação do
 * caso de uso (constituição, art. 6): se a auditoria falhar, a alteração também é desfeita. O estado
 * gravado é montado pelo módulo dono do dado, que sabe quais campos são pessoais e os deixa de fora.
 */
@Service
public class AuditService {

  /** Tipo de entidade das viagens (rota {@code /api/v1/audit/trips/{id}}). */
  public static final String TRIP = "TRIP";
  /** Tipo de entidade das transportadoras (spec 005, TEN-022). */
  public static final String CARRIER = "CARRIER";

  private final AuditLogPort auditLog;
  private final CurrentActorPort currentActor;
  private final CurrentTenantPort currentTenant;
  private final Clock clock;

  public AuditService(AuditLogPort auditLog, CurrentActorPort currentActor, CurrentTenantPort currentTenant,
      Clock clock) {
    this.auditLog = auditLog;
    this.currentActor = currentActor;
    this.currentTenant = currentTenant;
    this.clock = clock;
  }

  /**
   * @param before estado anterior (null na criação)
   * @param after estado novo; nunca com coordenadas nem endereços (LGPD)
   */
  @Transactional
  public void record(AuditAction action, String entityType, UUID entityId, Map<String, Object> before,
      Map<String, Object> after) {
    // TEN-015: o registro fica na transportadora do dado alterado, que é a do usuário
    auditLog.append(new AuditEntry(UUID.randomUUID(), currentTenant.requireTenant(), OffsetDateTime.now(clock), currentActor.currentActor(), action,
        entityType, entityId, before, after));
  }

  /**
   * Auditoria de uma operação da plataforma sobre uma transportadora (TEN-022). O registro fica na própria
   * transportadora alterada (TEN-015), que é a única que o banco aceita no escopo de plataforma (TEN-017).
   */
  @Transactional
  public void recordCarrierChange(AuditAction action, UUID carrierId, Map<String, Object> before,
      Map<String, Object> after) {
    auditLog.append(new AuditEntry(UUID.randomUUID(), carrierId, OffsetDateTime.now(clock), currentActor.currentActor(),
        action, CARRIER, carrierId, before, after));
  }

  @Transactional(readOnly = true)
  public PageResult<AuditEntry> tripHistory(UUID tripId, int page, int size) {
    return auditLog.findByEntity(currentTenant.requireTenant(), TRIP, tripId, page, size);
  }
}
