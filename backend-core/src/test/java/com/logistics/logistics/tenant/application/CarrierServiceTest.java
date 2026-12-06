package com.logistics.logistics.tenant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.logistics.logistics.audit.AuditAction;
import com.logistics.logistics.audit.AuditEntry;
import com.logistics.logistics.audit.AuditService;
import com.logistics.logistics.audit.InMemoryAuditLog;
import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.shared.application.TenantUnavailableException;
import com.logistics.logistics.shared.domain.InvalidFieldException;
import com.logistics.logistics.tenant.TenantDirectory;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;
import com.logistics.logistics.tenant.domain.CarrierStatusUnchangedException;

class CarrierServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

  private final InMemoryCarriers carriers = new InMemoryCarriers();
  private final InMemoryAuditLog auditLog = new InMemoryAuditLog();
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  // Escopo de plataforma: não há transportadora do usuário
  private final AuditService audit = new AuditService(auditLog, () -> "plataforma.dev", () -> {
    throw new TenantUnavailableException();
  }, clock);
  private final TenantDirectory directory = new TenantDirectory(carriers, Duration.ofSeconds(30));
  private final CarrierService service = new CarrierService(carriers, audit, directory, clock);

  // @req TEN-001, TEN-022
  @Test
  void createsActiveCarrierAndAuditsItInTheCarrier() {
    Carrier carrier = service.create("Rápido Sul Ltda", "11.222.333/0001-81");

    assertThat(carrier.status()).isEqualTo(CarrierStatus.ACTIVE);
    assertThat(carrier.cnpj().digits()).isEqualTo("11222333000181");
    AuditEntry entry = auditLog.entries.get(0);
    assertThat(entry.action()).isEqualTo(AuditAction.CARRIER_CREATED);
    assertThat(entry.entityType()).isEqualTo(AuditService.CARRIER);
    assertThat(entry.entityId()).isEqualTo(carrier.id());
    assertThat(entry.tenantId()).isEqualTo(carrier.id());
    assertThat(entry.actor()).isEqualTo("plataforma.dev");
    assertThat(entry.before()).isNull();
    assertThat(entry.after()).containsEntry("name", "Rápido Sul Ltda").containsEntry("cnpj", "11222333000181")
        .containsEntry("status", "ACTIVE");
  }

  // @req TEN-015, TEN-022
  @Test
  void statusChangeIsAuditedWithBeforeAndAfterAndReachesAccessChecks() {
    Carrier carrier = service.create("Rápido Sul Ltda", null);
    assertThat(directory.isActive(carrier.id())).isTrue();

    Carrier inactive = service.changeStatus(carrier.id(), CarrierStatus.INACTIVE);

    assertThat(inactive.status()).isEqualTo(CarrierStatus.INACTIVE);
    AuditEntry entry = auditLog.entries.get(1);
    assertThat(entry.action()).isEqualTo(AuditAction.CARRIER_STATUS_CHANGED);
    assertThat(entry.tenantId()).isEqualTo(carrier.id());
    assertThat(entry.before()).containsEntry("status", "ACTIVE");
    assertThat(entry.after()).containsEntry("status", "INACTIVE");
    // Sem transação ativa (teste unitário), o cache local é invalidado na hora (TEN-012)
    assertThat(directory.isActive(carrier.id())).isFalse();
  }

  // @req TEN-004, TEN-022
  @Test
  void refusedChangesAreNotAudited() {
    Carrier carrier = service.create("Rápido Sul Ltda", null);

    assertThatThrownBy(() -> service.changeStatus(carrier.id(), CarrierStatus.ACTIVE))
        .isInstanceOf(CarrierStatusUnchangedException.class);
    assertThatThrownBy(() -> service.create(" ", null)).isInstanceOf(InvalidFieldException.class);
    assertThatThrownBy(() -> service.create("Outra", "11222333000182")).isInstanceOf(InvalidFieldException.class);
    assertThatThrownBy(() -> service.changeStatus(UUID.randomUUID(), CarrierStatus.INACTIVE))
        .isInstanceOf(CarrierNotFoundException.class);
    assertThat(auditLog.entries).hasSize(1);
  }

  // @req TEN-003
  @Test
  void listsAndFindsCarriers() {
    Carrier b = service.create("Beta", null);
    Carrier a = service.create("Alfa", null);

    assertThat(service.list(null, 0, 20).items()).extracting(Carrier::name).containsExactly("Alfa", "Beta");
    assertThat(service.get(b.id())).isEqualTo(b);
    assertThat(service.list(CarrierStatus.INACTIVE, 0, 20).items()).isEmpty();
    assertThat(a.id()).isNotEqualTo(b.id());
  }

  static class InMemoryCarriers implements CarrierRepositoryPort {
    private final Map<UUID, Carrier> store = new HashMap<>();

    @Override
    public Carrier save(Carrier carrier) {
      store.put(carrier.id(), carrier);
      return carrier;
    }

    @Override
    public Optional<Carrier> findById(UUID id) {
      return Optional.ofNullable(store.get(id));
    }

    @Override
    public PageResult<Carrier> findAll(CarrierStatus status, int page, int size) {
      List<Carrier> all = new ArrayList<>(store.values().stream()
          .filter(c -> status == null || c.status() == status)
          .sorted(Comparator.comparing(Carrier::name)).toList());
      return new PageResult<>(all, page, size, all.size(), all.isEmpty() ? 0 : 1);
    }
  }
}
