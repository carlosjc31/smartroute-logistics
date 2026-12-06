package com.logistics.logistics.tenant.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.logistics.logistics.tenant.domain.CarrierStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Mapeamento JPA de tenant.carriers. O schema é controlado pelo Flyway (V5). */
@Entity
@Table(schema = "tenant", name = "carriers")
@Getter @Setter @NoArgsConstructor
public class CarrierEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 14, columnDefinition = "bpchar(14)")
    private String cnpj;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CarrierStatus status;

    @Column(nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(nullable = false)
    private OffsetDateTime updatedAt;
}
