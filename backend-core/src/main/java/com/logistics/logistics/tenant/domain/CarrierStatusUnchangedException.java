package com.logistics.logistics.tenant.domain;

import com.logistics.logistics.shared.domain.DomainException;

public class CarrierStatusUnchangedException extends DomainException {
  public CarrierStatusUnchangedException(CarrierStatus status) {
    super("A transportadora já está com o status " + status);
  }
}
