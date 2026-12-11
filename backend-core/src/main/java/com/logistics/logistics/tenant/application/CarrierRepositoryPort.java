package com.logistics.logistics.tenant.application;

import java.util.Optional;
import java.util.UUID;

import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;

public interface CarrierRepositoryPort {

  /**
   * Grava a transportadora (nova ou alterada) e confirma no banco na hora.
   *
   * @throws DuplicateCnpjException se o CNPJ já pertencer a outra transportadora
   */
  Carrier save(Carrier carrier);

  Optional<Carrier> findById(UUID id);

  /** Em ordem alfabética do nome, opcionalmente filtrando por status (TEN-003). */
  PageResult<Carrier> findAll(CarrierStatus status, int page, int size);
}
