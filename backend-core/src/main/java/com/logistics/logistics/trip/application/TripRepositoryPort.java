package com.logistics.logistics.trip.application;

import java.util.Optional;
import java.util.UUID;

import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.trip.domain.Trip;
import com.logistics.logistics.trip.domain.TripStatus;

public interface TripRepositoryPort {
  Trip save(Trip trip);

  /** Só encontra a viagem se ela for da transportadora informada (TEN-014). */
  Optional<Trip> findById(UUID tenantId, UUID id);

  /** Viagens da transportadora, da mais recente para a mais antiga, opcionalmente filtrando por status. */
  PageResult<Trip> findAll(UUID tenantId, TripStatus status, int page, int size);
}
