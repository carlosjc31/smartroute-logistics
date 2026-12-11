package com.logistics.logistics.trip;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.logistics.logistics.shared.tenant.TenantScopedEvent;

/**
 * Uma viagem foi criada. Publicado na transação da criação; ouvintes com {@code @ApplicationModuleListener}
 * recebem depois do commit, pelo outbox. Sem coordenadas nem endereços (LGPD): quem precisar do detalhe
 * consulta o módulo de viagens, na transportadora do evento (TEN-016, TEN-019).
 */
public record TripCreated(UUID tripId, UUID tenantId, String status, OffsetDateTime departureTime, OffsetDateTime occurredAt)
    implements TenantScopedEvent {}
