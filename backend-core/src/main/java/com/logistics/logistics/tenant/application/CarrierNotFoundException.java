package com.logistics.logistics.tenant.application;

import java.util.UUID;

import com.logistics.logistics.shared.application.NotFoundException;

public class CarrierNotFoundException extends NotFoundException {
  public CarrierNotFoundException(UUID id) {
    super("Transportadora não encontrada: " + id);
  }
}
