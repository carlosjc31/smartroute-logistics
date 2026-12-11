package com.logistics.logistics.performance;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import com.logistics.logistics.support.AppUserPostgres;

/**
 * Carga da listagem de viagens com RLS (TEN-041): 1 milhão de viagens em 10 transportadoras, a API conectada
 * como membro de {@code smartroute_app} (a RLS vale) e a medida pela rota HTTP, com 10 clientes concorrentes.
 * Roda só no perfil Maven {@code perf} ({@code ./mvnw verify -Pperf}), no workflow {@code perf.yml}. Sem Docker o
 * teste falha em vez de ser pulado, para o workflow não passar sem medir.
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TripListPerformancePerfIT {

  static final int TENANTS = 10;
  static final int TRIPS_PER_TENANT = 100_000;
  static final int CLIENTS = 10;
  static final int WARMUP_PER_CLIENT = 30;
  static final int MEASURED_PER_CLIENT = 100;
  static final Duration P95_LIMIT = Duration.ofMillis(300);

  @Container
  static final PostgreSQLContainer<?> POSTGRES = AppUserPostgres.container()
      .withCommand("postgres", "-c", "shared_buffers=256MB", "-c", "max_wal_size=2GB");

  static final WireMockServer JWKS = new WireMockServer(wireMockConfig().dynamicPort());
  static final String REALM_PATH = "/realms/smartroute";
  static final String JWKS_PATH = REALM_PATH + "/protocol/openid-connect/certs";
  static final RSAKey SIGNING_KEY = rsaKey();

  static {
    JWKS.start();
    JWKS.stubFor(get(JWKS_PATH).willReturn(okJson(new JWKSet(SIGNING_KEY.toPublicJWK()).toString())));
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    AppUserPostgres.register(registry, POSTGRES);
    registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> JWKS.baseUrl() + REALM_PATH);
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> JWKS.baseUrl() + JWKS_PATH);
    registry.add("ai-engine.token", () -> "perf-not-used");
    registry.add("ai-engine.url", JWKS::baseUrl);
    // O limite por usuário barraria a carga; ele não faz parte do que se mede aqui
    registry.add("app.security.rate-limit.enabled", () -> "false");
  }

  @AfterAll
  static void stop() {
    JWKS.stop();
  }

  @LocalServerPort int port;

  // @req TEN-041
  @Test
  void listingStaysUnder300msAtP95WithAMillionTrips() throws Exception {
    List<UUID> tenants = seed();
    List<String> tokens = tenants.stream().map(t -> token("despacho-" + t, t)).toList();
    HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    run(http, tokens, WARMUP_PER_CLIENT);
    List<Long> samples = run(http, tokens, MEASURED_PER_CLIENT);

    Collections.sort(samples);
    long p50 = percentile(samples, 0.50);
    long p95 = percentile(samples, 0.95);
    long p99 = percentile(samples, 0.99);
    System.out.printf("TEN-041: %d requisições, p50=%d ms, p95=%d ms, p99=%d ms%n", samples.size(), p50, p95, p99);
    assertThat(Duration.ofMillis(p95)).isLessThan(P95_LIMIT);
  }

  /** Cria as transportadoras e as viagens como dono das tabelas (sem RLS), como faria um backfill. */
  private static List<UUID> seed() throws SQLException {
    List<UUID> tenants = new ArrayList<>();
    try (Connection owner = POSTGRES.createConnection(""); Statement sql = owner.createStatement()) {
      for (int i = 1; i <= TENANTS; i++) {
        UUID id = UUID.fromString(String.format("00000000-0000-4000-8000-%012d", 100 + i));
        tenants.add(id);
        sql.execute(String.format("""
            INSERT INTO tenant.carriers (id, name, cnpj, status, created_at, updated_at)
            VALUES ('%s', 'Carga %02d', '%014d', 'ACTIVE', now(), now())""", id, i, 90_000_000_000_000L + i));
      }
      sql.execute(String.format("""
          INSERT INTO trip.trips (id, tenant_id, origin_lat, origin_lng, dest_lat, dest_lng, payload_weight, status,
            departure_time, created_at, predicted_arrival, eta_source, eta_model_version, origin_label,
            destination_label)
          SELECT gen_random_uuid(), c.id, -23.55, -46.63, -22.9, -43.17, 10,
            (ARRAY['PENDING','IN_TRANSIT','DELAYED','COMPLETED','CANCELLED'])[1 + g %% 5],
            now() - g * interval '1 minute', now() - g * interval '1 minute', now() - g * interval '1 minute' + interval '5 hours',
            'MODEL', 'v1.0-random-forest', 'Origem', 'Destino'
          FROM generate_series(1, %d) g
          CROSS JOIN (SELECT id FROM tenant.carriers WHERE name LIKE 'Carga %%') c""", TRIPS_PER_TENANT));
      sql.execute("VACUUM ANALYZE trip.trips");
      try (var count = sql.executeQuery("SELECT count(*) FROM trip.trips")) {
        count.next();
        assertThat(count.getLong(1)).isEqualTo((long) TENANTS * TRIPS_PER_TENANT);
      }
    }
    return tenants;
  }

  /** Cada cliente usa o token de uma transportadora e alterna página e filtro de status. */
  private List<Long> run(HttpClient http, List<String> tokens, int requestsPerClient) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(CLIENTS);
    try {
      List<Future<List<Long>>> clients = new ArrayList<>();
      for (int c = 0; c < CLIENTS; c++) {
        String token = tokens.get(c % tokens.size());
        clients.add(pool.submit(() -> {
          List<Long> durations = new ArrayList<>();
          for (int r = 0; r < requestsPerClient; r++) {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            String query = "page=" + random.nextInt(10) + "&size=20" + (random.nextBoolean() ? "&status=PENDING" : "");
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/trips?" + query))
                .header("Authorization", "Bearer " + token).GET().build();
            long start = System.nanoTime();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            durations.add(Duration.ofNanos(System.nanoTime() - start).toMillis());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
          }
          return durations;
        }));
      }
      List<Long> all = new ArrayList<>();
      for (Future<List<Long>> client : clients) all.addAll(client.get());
      return all;
    } finally {
      pool.shutdownNow();
    }
  }

  private static long percentile(List<Long> sorted, double p) {
    return sorted.get((int) Math.ceil(p * sorted.size()) - 1);
  }

  private static String token(String username, UUID tenant) {
    Instant now = Instant.now();
    JWTClaimsSet claims = new JWTClaimsSet.Builder()
        .issuer(JWKS.baseUrl() + REALM_PATH)
        .subject(username)
        .audience("smartroute-api")
        .claim("preferred_username", username)
        .claim("realm_access", Map.of("roles", List.of("DISPATCHER")))
        .claim("tenant_id", tenant.toString())
        .issueTime(Date.from(now))
        .expirationTime(Date.from(now.plus(Duration.ofHours(1))))
        .build();
    try {
      SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.getKeyID()).build(), claims);
      jwt.sign(new RSASSASigner(SIGNING_KEY));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  private static RSAKey rsaKey() {
    try {
      return new RSAKeyGenerator(2048).keyID("perf-key").generate();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }
}
