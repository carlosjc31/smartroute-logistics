package com.logistics.logistics.tenant.infrastructure.web;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.logistics.logistics.api.CarriersApi;
import com.logistics.logistics.api.dto.CarrierDTO;
import com.logistics.logistics.api.dto.CarrierPageDTO;
import com.logistics.logistics.api.dto.CarrierRequestDTO;
import com.logistics.logistics.api.dto.CarrierStatusDTO;
import com.logistics.logistics.api.dto.CarrierStatusUpdateDTO;
import com.logistics.logistics.tenant.application.CarrierService;

/** Cadastro de transportadoras, só para PLATFORM_ADMIN (TEN-020, ver {@code SecurityConfig}). */
@RestController
public class CarrierController implements CarriersApi {

  private final CarrierService carriers;

  public CarrierController(CarrierService carriers) {
    this.carriers = carriers;
  }

  @Override
  public ResponseEntity<CarrierDTO> createCarrier(CarrierRequestDTO request) {
    CarrierDTO created = CarrierApiMapper.toDto(carriers.create(request.getName(), request.getCnpj()));
    URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.getId()).toUri();
    return ResponseEntity.created(location).body(created);
  }

  @Override
  public ResponseEntity<CarrierPageDTO> listCarriers(CarrierStatusDTO status, Integer page, Integer size) {
    return ResponseEntity.ok(CarrierApiMapper.toPage(carriers.list(CarrierApiMapper.toDomain(status), page, size)));
  }

  @Override
  public ResponseEntity<CarrierDTO> getCarrier(UUID id) {
    return ResponseEntity.ok(CarrierApiMapper.toDto(carriers.get(id)));
  }

  @Override
  public ResponseEntity<CarrierDTO> updateCarrierStatus(UUID id, CarrierStatusUpdateDTO update) {
    return ResponseEntity.ok(CarrierApiMapper.toDto(
        carriers.changeStatus(id, CarrierApiMapper.toDomain(update.getStatus()))));
  }
}
