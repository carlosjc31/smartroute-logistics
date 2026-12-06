package com.logistics.logistics.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.logistics.shared.security.KeycloakRolesConverter;
import com.logistics.logistics.shared.tenant.TenantContext;
import com.logistics.logistics.support.AppUserPostgres;
import com.logistics.logistics.support.TestTenants;
import com.logistics.logistics.trip.TripCreated;
import com.logistics.logistics.trip.application.EtaPredictionPort;
import com.logistics.logistics.trip.application.TripNotFoundException;
import com.logistics.logistics.trip.application.TripService;
import com.logistics.logistics.trip.domain.EtaPrediction;
import com.logistics.logistics.trip.domain.EtaSource;

/**
 * Isolamento por transportadora de ponta a ponta, com a Row-Level Security valendo: PostgreSQL 15 de verdade e a API
 * conectada como membro de {@code smartroute_app}, sem BYPASSRLS (ADR 0010). Os tokens são simulados pelo
 * spring-security-test, mas passam pela cadeia de segurança e pelo interceptor reais. Exige Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@Import({TenantIsolationIT.TripCreatedReader.class, TenantIsolationIT.UntenantedReader.class})
class TenantIsolationIT {

  @Container
  static final PostgreSQLContainer<?> POSTGRES = AppUserPostgres.container();

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    AppUserPostgres.register(registry, POSTGRES);
    registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> "http://localhost/realms/smartroute");
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> "http://localhost:1/certs");
    registry.add("ai-engine.token", () -> "it-token");
  }

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired TripCreatedReader tripCreatedReader;
  @Autowired UntenantedReader untenantedReader;
  @Autowired ApplicationEventPublisher events;
  @Autowired TransactionTemplate transactions;
  @MockBean EtaPredictionPort eta;

  @BeforeEach
  void carriersAndEta() {
    JdbcTemplate owner = new JdbcTemplate(
        new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    for (UUID id : List.of(TestTenants.A, TestTenants.B))
      owner.update("""
          INSERT INTO tenant.carriers (id, name, status, created_at, updated_at)
          VALUES (?, ?, 'ACTIVE', now(), now()) ON CONFLICT (id) DO NOTHING""", id, "Transportadora " + id);
    when(eta.predict(any())).thenReturn(new EtaPrediction(4.92, 0.89, "v-it", EtaSource.MODEL));
  }

  private static JwtRequestPostProcessor user(UUID tenant, String username, String... roles) {
    return jwt().jwt(token -> token.subject(username).claim("preferred_username", username)
            .claim("realm_access", Map.of("roles", List.of(roles))).claim("tenant_id", tenant.toString()))
        .authorities(new KeycloakRolesConverter());
  }

  private static final JwtRequestPostProcessor DISPATCHER_A = user(TestTenants.A, "despacho.a", "DISPATCHER");
  private static final JwtRequestPostProcessor ADMIN_A = user(TestTenants.A, "admin.a", "ADMIN");
  private static final JwtRequestPostProcessor DISPATCHER_B = user(TestTenants.B, "despacho.b", "DISPATCHER");

  private UUID createTrip(JwtRequestPostProcessor as, String extraField) throws Exception {
    String body = """
        {"originLat": -23.55, "originLng": -46.63, "destLat": -22.90, "destLng": -43.17,
         "payloadWeight": 10, "departureTime": "2030-01-01T08:00:00-03:00"%s}""".formatted(extraField);
    String created = mvc.perform(post("/api/v1/trips").with(as).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    return UUID.fromString(json.readTree(created).get("id").asText());
  }

  private JsonNode read(String content) throws Exception {
    return json.readTree(content);
  }

  // @req TEN-013, TEN-014
  @Test
  void carrierSeesOnlyItsTripsAndForeignTripsBehaveAsUnknown() throws Exception {
    UUID v1 = createTrip(DISPATCHER_A, "");
    UUID v2 = createTrip(DISPATCHER_B, "");

    JsonNode page = read(mvc.perform(get("/api/v1/trips").param("size", "100").with(DISPATCHER_A))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    List<String> ids = page.get("items").findValuesAsText("id");
    assertThat(ids).contains(v1.toString()).doesNotContain(v2.toString());
    assertThat(page.get("totalItems").asLong()).isEqualTo(ids.size());

    UUID unknown = UUID.randomUUID();
    JsonNode foreign = read(mvc.perform(get("/api/v1/trips/{id}", v2).with(DISPATCHER_A))
        .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
    JsonNode missing = read(mvc.perform(get("/api/v1/trips/{id}", unknown).with(DISPATCHER_A))
        .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
    assertThat(foreign.toString().replace(v2.toString(), "ID")).isEqualTo(missing.toString().replace(unknown.toString(), "ID"));

    // 404 antes da regra de transição (PENDING → COMPLETED seria 409) e da validação do corpo
    mvc.perform(patch("/api/v1/trips/{id}/status", v2).with(DISPATCHER_A)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"IN_TRANSIT\"}"))
        .andExpect(status().isNotFound());
    mvc.perform(patch("/api/v1/trips/{id}/status", v2).with(DISPATCHER_A)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"COMPLETED\"}"))
        .andExpect(status().isNotFound());
    mvc.perform(patch("/api/v1/trips/{id}/status", v2).with(DISPATCHER_A)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"VOANDO\"}"))
        .andExpect(status().isNotFound());

    mvc.perform(get("/api/v1/trips/{id}", v2).with(DISPATCHER_B))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
    mvc.perform(get("/api/v1/audit/trips/{id}", v2).with(ADMIN_A))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(0))
        .andExpect(jsonPath("$.items").isEmpty());
  }

  // @req TEN-010
  @Test
  void carrierInTheBodyIsIgnored() throws Exception {
    UUID trip = createTrip(DISPATCHER_A, ", \"tenantId\": \"" + TestTenants.B + "\"");

    mvc.perform(get("/api/v1/trips/{id}", trip).with(DISPATCHER_A)).andExpect(status().isOk());
    mvc.perform(get("/api/v1/trips/{id}", trip).with(DISPATCHER_B)).andExpect(status().isNotFound());
  }

  // @req TEN-016, TEN-019
  @Test
  void eventListenerRunsInTheEventsCarrier() throws Exception {
    UUID trip = createTrip(DISPATCHER_A, "");

    await().atMost(Duration.ofSeconds(10)).until(() -> tripCreatedReader.found().contains(trip));
  }

  // @req TEN-019
  @Test
  void workWithoutCarrierSeesNoTrips() throws Exception {
    UUID trip = createTrip(DISPATCHER_A, "");
    UUID marker = UUID.randomUUID();

    TenantContext.runAs(TestTenants.A,
        () -> transactions.executeWithoutResult(status -> events.publishEvent(new Untenanted(marker))));

    await().atMost(Duration.ofSeconds(10)).until(() -> untenantedReader.counts().containsKey(marker));
    assertThat(untenantedReader.counts().get(marker)).isZero();
    assertThat(trip).isNotNull();
  }

  record Untenanted(UUID marker) {}

  /** Consumidor de TripCreated como o da #43: lê a viagem pelo id do evento, pelo caso de uso do módulo. */
  @TestComponent
  static class TripCreatedReader {
    private final Set<UUID> found = ConcurrentHashMap.newKeySet();
    private final TripService trips;

    TripCreatedReader(TripService trips) {
      this.trips = trips;
    }

    @ApplicationModuleListener
    void on(TripCreated event) {
      try {
        found.add(trips.getTrip(event.tripId()).id());
      } catch (TripNotFoundException e) {
        // sem a transportadora do evento, a viagem não seria encontrada e o teste falharia por timeout
      }
    }

    public Set<UUID> found() {
      return found;
    }
  }

  /** Evento sem transportadora: o ouvinte roda sem tenant e a RLS não deixa ver viagem nenhuma. */
  @TestComponent
  static class UntenantedReader {
    private final Map<UUID, Long> counts = new ConcurrentHashMap<>();
    private final JdbcTemplate jdbc;

    UntenantedReader(JdbcTemplate jdbc) {
      this.jdbc = jdbc;
    }

    @ApplicationModuleListener
    void on(Untenanted event) {
      counts.put(event.marker(), jdbc.queryForObject("SELECT count(*) FROM trip.trips", Long.class));
    }

    public Map<UUID, Long> counts() {
      return counts;
    }
  }
}
