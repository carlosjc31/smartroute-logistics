package com.logistics.logistics.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.tenant.application.CarrierRepositoryPort;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;

class CachedTenantDirectoryTest {

  private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 6, 10, 0, 0, 0, ZoneOffset.UTC);

  private final Map<UUID, Carrier> store = new HashMap<>();
  private final AtomicLong nanos = new AtomicLong();
  private final TenantDirectory directory = new TenantDirectory(new CarrierRepositoryPort() {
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
      throw new UnsupportedOperationException();
    }
  }, Duration.ofSeconds(30), nanos::get);

  // @req TEN-011
  @Test
  void unknownOrNullCarrierIsNotActive() {
    assertThat(directory.isActive(UUID.randomUUID())).isFalse();
    assertThat(directory.isActive(null)).isFalse();
  }

  // @req TEN-012
  @Test
  void deactivationMadeElsewhereIsSeenWithin30Seconds() {
    Carrier carrier = Carrier.create("Rápido Sul Ltda", null, NOW);
    store.put(carrier.id(), carrier);
    assertThat(directory.isActive(carrier.id())).isTrue();

    // Outra instância desativa: esta só vê depois que o cache expira
    store.put(carrier.id(), carrier.changeStatus(CarrierStatus.INACTIVE, NOW));
    nanos.addAndGet(TimeUnit.SECONDS.toNanos(29));
    assertThat(directory.isActive(carrier.id())).isTrue();
    nanos.addAndGet(TimeUnit.SECONDS.toNanos(2));
    assertThat(directory.isActive(carrier.id())).isFalse();
  }

  // @req TEN-012
  @Test
  void localChangeInvalidatesImmediately() {
    Carrier carrier = Carrier.create("Rápido Sul Ltda", null, NOW).changeStatus(CarrierStatus.INACTIVE, NOW);
    store.put(carrier.id(), carrier);
    assertThat(directory.isActive(carrier.id())).isFalse();

    store.put(carrier.id(), carrier.changeStatus(CarrierStatus.ACTIVE, NOW));
    directory.invalidate(carrier.id());

    assertThat(directory.isActive(carrier.id())).isTrue();
  }
}
