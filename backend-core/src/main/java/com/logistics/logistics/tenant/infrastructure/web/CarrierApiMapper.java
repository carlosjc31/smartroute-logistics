package com.logistics.logistics.tenant.infrastructure.web;

import com.logistics.logistics.api.dto.CarrierDTO;
import com.logistics.logistics.api.dto.CarrierPageDTO;
import com.logistics.logistics.api.dto.CarrierStatusDTO;
import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;

/** Converte entre o domínio de transportadoras e os DTOs gerados do contrato. */
final class CarrierApiMapper {

  private CarrierApiMapper() {}

  static CarrierDTO toDto(Carrier carrier) {
    CarrierDTO dto = new CarrierDTO(carrier.id(), carrier.name(), toDto(carrier.status()), carrier.createdAt(),
        carrier.updatedAt());
    dto.setCnpj(carrier.cnpj() == null ? null : carrier.cnpj().digits());
    return dto;
  }

  static CarrierPageDTO toPage(PageResult<Carrier> page) {
    return new CarrierPageDTO(page.items().stream().map(CarrierApiMapper::toDto).toList(), page.page(), page.size(),
        page.totalItems(), page.totalPages());
  }

  static CarrierStatus toDomain(CarrierStatusDTO status) {
    return status == null ? null : CarrierStatus.valueOf(status.name());
  }

  static CarrierStatusDTO toDto(CarrierStatus status) {
    return CarrierStatusDTO.valueOf(status.name());
  }
}
