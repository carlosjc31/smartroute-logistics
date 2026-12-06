package com.logistics.logistics.tenant.infrastructure.persistence;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.logistics.logistics.tenant.domain.CarrierStatus;

public interface CarrierJpaRepository extends JpaRepository<CarrierEntity, UUID> {

  Page<CarrierEntity> findByStatus(CarrierStatus status, Pageable pageable);

  boolean existsByCnpjAndIdNot(String cnpj, UUID id);
}
