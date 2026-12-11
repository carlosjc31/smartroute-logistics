package com.logistics.logistics.tenant.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.logistics.logistics.shared.domain.InvalidFieldException;

/**
 * Transportadora (tenant). Imutável: as operações devolvem uma nova instância.
 *
 * @param cnpj opcional nesta etapa (documentos fiscais ficam para a #44)
 */
public record Carrier(
  UUID id,
  String name,
  Cnpj cnpj,
  CarrierStatus status,
  OffsetDateTime createdAt,
  OffsetDateTime updatedAt
) {
  public static final int NAME_MAX_LENGTH = 120;

  public Carrier {
    if (id == null || status == null || createdAt == null || updatedAt == null)
      throw new IllegalArgumentException("Transportadora incompleta");
    if (name == null || name.isEmpty() || name.length() > NAME_MAX_LENGTH || !name.equals(name.strip()))
      throw new InvalidFieldException("name", "Nome deve ter de 1 a 120 caracteres, sem espaços nas pontas");
  }

  /** Nova transportadora, sempre ativa (TEN-001). */
  public static Carrier create(String name, Cnpj cnpj, OffsetDateTime now) {
    return new Carrier(UUID.randomUUID(), name, cnpj, CarrierStatus.ACTIVE, now, now);
  }

  /** TEN-004: só muda entre ACTIVE e INACTIVE; pedir o status atual é recusado. */
  public Carrier changeStatus(CarrierStatus target, OffsetDateTime now) {
    if (target == null)
      throw new InvalidFieldException("status", "Status é obrigatório");
    if (target == status)
      throw new CarrierStatusUnchangedException(status);
    return new Carrier(id, name, cnpj, target, createdAt, now);
  }

  public boolean isActive() {
    return status == CarrierStatus.ACTIVE;
  }
}
