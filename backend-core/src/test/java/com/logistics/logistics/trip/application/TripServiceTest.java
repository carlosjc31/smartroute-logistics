package com.logistics.logistics.trip.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.logistics.logistics.audit.AuditAction;
import com.logistics.logistics.audit.AuditEntry;
import com.logistics.logistics.audit.AuditService;
import com.logistics.logistics.audit.InMemoryAuditLog;
import com.logistics.logistics.shared.application.CurrentTenantPort;
import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.shared.domain.Coordinates;
import com.logistics.logistics.support.TestTenants;
import com.logistics.logistics.trip.TripCreated;
import com.logistics.logistics.trip.TripStatusChanged;
import com.logistics.logistics.trip.domain.EtaPrediction;
import com.logistics.logistics.trip.domain.EtaSource;
import com.logistics.logistics.trip.domain.HeuristicEtaEstimator;
import com.logistics.logistics.trip.domain.InvalidStatusTransitionException;
import com.logistics.logistics.trip.domain.Trip;
import com.logistics.logistics.trip.domain.TripStatus;

class TripServiceTest {

  private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");
  private static final OffsetDateTime DEPARTURE = OffsetDateTime.of(2030, 1, 2, 14, 0, 0, 0, ZoneOffset.ofHours(-3));

  private final InMemoryTrips repository = new InMemoryTrips();
  private final StubEta eta = new StubEta();
  private final InMemoryAuditLog auditLog = new InMemoryAuditLog();
  private final List<Object> events = new ArrayList<>();
  private UUID tenant = TestTenants.A;
  private TripService service;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    CurrentTenantPort currentTenant = () -> tenant;
    service = new TripService(repository, eta, new AuditService(auditLog, () -> "ana.despacho", currentTenant, clock),
        events::add, currentTenant, clock);
  }

  private CreateTripCommand command() {
    return new CreateTripCommand(new Coordinates(-23.55, -46.63), new Coordinates(-22.90, -43.17),
        "São Paulo", "Rio de Janeiro", 12.0, DEPARTURE);
  }

  // @req TRIP-003
  @Test
  void createsTripWithModelPrediction() {
    eta.next = new EtaPrediction(5.5, 0.89, "v1.0-random-forest", EtaSource.MODEL);

    Trip trip = service.createTrip(command());

    assertThat(trip.predictedArrival()).isEqualTo(DEPARTURE.plusMinutes(330));
    assertThat(trip.etaSource()).isEqualTo(EtaSource.MODEL);
    assertThat(trip.createdAt().toInstant()).isEqualTo(NOW);
    assertThat(repository.findById(TestTenants.A, trip.id())).isPresent();
  }

  // @req TEN-010, TEN-013
  @Test
  void newTripBelongsToTheUsersCarrier() {
    eta.next = new EtaPrediction(5.0, null, "v1", EtaSource.MODEL);

    Trip trip = service.createTrip(command());

    assertThat(trip.tenantId()).isEqualTo(TestTenants.A);
    assertThat(auditLog.entries).singleElement().extracting(AuditEntry::tenantId).isEqualTo(TestTenants.A);
  }

  // @req TEN-013
  @Test
  void listsOnlyTripsOfTheUsersCarrierWithMatchingTotals() {
    eta.next = new EtaPrediction(5.0, null, "v1", EtaSource.MODEL);
    Trip ofA = service.createTrip(command());
    tenant = TestTenants.B;
    Trip ofB = service.createTrip(command());

    PageResult<Trip> page = service.listTrips(null, 0, 20);

    assertThat(page.items()).extracting(Trip::id).containsExactly(ofB.id());
    assertThat(page.totalItems()).isEqualTo(1);
    assertThat(page.items()).extracting(Trip::id).doesNotContain(ofA.id());
  }

  // @req TEN-014
  @Test
  void tripOfAnotherCarrierBehavesAsUnknownAndIsNotChanged() {
    eta.next = new EtaPrediction(5.0, null, "v1", EtaSource.MODEL);
    tenant = TestTenants.B;
    Trip ofB = service.createTrip(command());
    events.clear();
    int auditBefore = auditLog.entries.size();
    tenant = TestTenants.A;

    assertThatThrownBy(() -> service.getTrip(ofB.id())).isInstanceOf(TripNotFoundException.class);
    // 404 antes da regra de transição: COMPLETED a partir de PENDING seria 409 se a viagem fosse visível
    assertThatThrownBy(() -> service.updateStatus(ofB.id(), TripStatus.COMPLETED))
        .isInstanceOf(TripNotFoundException.class);
    assertThat(repository.findById(TestTenants.B, ofB.id())).contains(ofB);
    assertThat(auditLog.entries).hasSize(auditBefore);
    assertThat(events).isEmpty();
  }

  // @req TRIP-004
  @Test
  void fallsBackToHeuristicWhenAiEngineIsDown() {
    eta.failure = new EtaPredictionUnavailableException("offline", null);

    Trip trip = service.createTrip(command());

    assertThat(trip.etaSource()).isEqualTo(EtaSource.FALLBACK);
    assertThat(trip.etaModelVersion()).isEqualTo(HeuristicEtaEstimator.VERSION);
    assertThat(trip.predictedArrival()).isAfter(DEPARTURE);
  }

  // @req TRIP-008
  @Test
  void updatesStatusAndRecordsArrival() {
    eta.next = new EtaPrediction(5.0, null, "v1", EtaSource.MODEL);
    Trip trip = service.createTrip(command());

    service.updateStatus(trip.id(), TripStatus.IN_TRANSIT);
    Trip done = service.updateStatus(trip.id(), TripStatus.COMPLETED);

    assertThat(done.status()).isEqualTo(TripStatus.COMPLETED);
    assertThat(done.actualArrival().toInstant()).isEqualTo(NOW);
  }

  // @req TRIP-010
  @Test
  void auditsCreationAndEveryStatusChange() {
    eta.next = new EtaPrediction(5.0, null, "v1", EtaSource.MODEL);
    Trip trip = service.createTrip(command());
    service.updateStatus(trip.id(), TripStatus.IN_TRANSIT);

    List<AuditEntry> history = auditLog.entries;
    assertThat(history).extracting(AuditEntry::action)
        .containsExactly(AuditAction.TRIP_CREATED, AuditAction.TRIP_STATUS_CHANGED);
    assertThat(history).allSatisfy(entry -> {
      assertThat(entry.actor()).isEqualTo("ana.despacho");
      assertThat(entry.entityId()).isEqualTo(trip.id());
    });
    assertThat(history.get(0).before()).isNull();
    assertThat(history.get(1).before()).containsEntry("status", "PENDING");
    assertThat(history.get(1).after()).containsEntry("status", "IN_TRANSIT");
  }

  // @req TRIP-010
  @Test
  void rejectedTransitionIsNotAudited() {
    eta.next = new EtaPrediction(5.0, null, "v1", EtaSource.MODEL);
    UUID id = service.createTrip(command()).id();

    assertThatThrownBy(() -> service.updateStatus(id, TripStatus.COMPLETED));
    assertThat(auditLog.entries).hasSize(1);
  }

  // @req TRIP-014, TEN-016
  @Test
  void publishesEventsWithoutPersonalData() {
    eta.next = new EtaPrediction(5.0, 0.89, "v1", EtaSource.MODEL);
    Trip trip = service.createTrip(command());
    service.updateStatus(trip.id(), TripStatus.IN_TRANSIT);

    assertThat(events).containsExactly(
        new TripCreated(trip.id(), TestTenants.A, "PENDING", DEPARTURE, trip.createdAt()),
        new TripStatusChanged(trip.id(), TestTenants.A, "PENDING", "IN_TRANSIT", NOW.atOffset(ZoneOffset.UTC)));
    // Records sem campos de localização: só id, status e datas
    assertThat(TripCreated.class.getRecordComponents()).extracting(c -> c.getName())
        .containsExactly("tripId", "tenantId", "status", "departureTime", "occurredAt");
    assertThat(TripStatusChanged.class.getRecordComponents()).extracting(c -> c.getName())
        .containsExactly("tripId", "tenantId", "previousStatus", "status", "occurredAt");
  }

  // @req TRIP-014
  @Test
  void rejectedTransitionPublishesNoEvent() {
    eta.next = new EtaPrediction(5.0, 0.89, "v1", EtaSource.MODEL);
    Trip trip = service.createTrip(command());
    events.clear();

    assertThatThrownBy(() -> service.updateStatus(trip.id(), TripStatus.COMPLETED))
        .isInstanceOf(InvalidStatusTransitionException.class);
    assertThat(events).isEmpty();
  }

  // @req TRIP-007
  @Test
  void rejectsInvalidTransition() {
    eta.next = new EtaPrediction(5.0, null, "v1", EtaSource.MODEL);
    UUID id = service.createTrip(command()).id();

    assertThatThrownBy(() -> service.updateStatus(id, TripStatus.COMPLETED))
        .isInstanceOf(InvalidStatusTransitionException.class);
  }

  // @req TRIP-006
  @Test
  void unknownTripThrowsNotFound() {
    assertThatThrownBy(() -> service.getTrip(UUID.randomUUID())).isInstanceOf(TripNotFoundException.class);
  }

  static class StubEta implements EtaPredictionPort {
    EtaPrediction next;
    RuntimeException failure;

    @Override
    public EtaPrediction predict(Trip trip) {
      if (failure != null)
        throw failure;
      return next;
    }
  }

  static class InMemoryTrips implements TripRepositoryPort {
    private final Map<UUID, Trip> trips = new HashMap<>();

    @Override
    public Trip save(Trip trip) {
      trips.put(trip.id(), trip);
      return trip;
    }

    @Override
    public Optional<Trip> findById(UUID tenantId, UUID id) {
      return Optional.ofNullable(trips.get(id)).filter(t -> t.tenantId().equals(tenantId));
    }

    @Override
    public PageResult<Trip> findAll(UUID tenantId, TripStatus status, int page, int size) {
      List<Trip> all = new ArrayList<>(trips.values().stream()
          .filter(t -> t.tenantId().equals(tenantId))
          .filter(t -> status == null || t.status() == status)
          .sorted(Comparator.comparing(Trip::createdAt).reversed())
          .toList());
      int from = Math.min(page * size, all.size());
      int to = Math.min(from + size, all.size());
      return new PageResult<>(all.subList(from, to), page, size, all.size(), (all.size() + size - 1) / size);
    }
  }
}
