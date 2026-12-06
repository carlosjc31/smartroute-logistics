package com.logistics.logistics.trip.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.logistics.logistics.trip.domain.TripStatus;

public interface TripJpaRepository extends JpaRepository<TripEntity, UUID> {

  Optional<TripEntity> findByIdAndTenantId(UUID id, UUID tenantId);

  Page<TripEntity> findByTenantId(UUID tenantId, Pageable pageable);

  Page<TripEntity> findByTenantIdAndStatus(UUID tenantId, TripStatus status, Pageable pageable);
}
