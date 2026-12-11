package com.logistics.logistics.trip;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.logistics.logistics.shared.tenant.TenantScopedEvent;

/** O status de uma viagem mudou (por exemplo IN_TRANSIT → DELAYED). Sem dados pessoais. */
public record TripStatusChanged(UUID tripId, UUID tenantId, String previousStatus, String status, OffsetDateTime occurredAt)
    implements TenantScopedEvent {}
