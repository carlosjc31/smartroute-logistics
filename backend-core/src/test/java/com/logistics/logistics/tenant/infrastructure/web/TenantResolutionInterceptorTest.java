package com.logistics.logistics.tenant.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import com.logistics.logistics.shared.application.TenantUnavailableException;
import com.logistics.logistics.shared.tenant.TenantContext;
import com.logistics.logistics.support.TestTenants;

class TenantResolutionInterceptorTest {

  private final TenantResolutionInterceptor interceptor =
      new TenantResolutionInterceptor(new TestTenants.ActiveDirectory().tenantDirectoryForTests());
  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/trips");
  private final MockHttpServletResponse response = new MockHttpServletResponse();

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
    MDC.clear();
  }

  private static void authenticate(Map<String, Object> claims) {
    Jwt.Builder jwt = Jwt.withTokenValue("t").header("alg", "none").subject("ana.despacho")
        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
    claims.forEach(jwt::claim);
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt.build(), List.of()));
  }

  // @req TEN-010, TEN-040
  @Test
  void setsTheCarrierOfTheClaimAndTheLogContextAndClearsThemAtTheEnd() {
    authenticate(Map.of("tenant_id", TestTenants.A.toString()));
    // Um cabeçalho ou parâmetro com outra transportadora não tem efeito
    request.addHeader("X-Tenant-Id", TestTenants.B.toString());
    request.addParameter("tenantId", TestTenants.B.toString());

    assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

    assertThat(TenantContext.currentTenant()).contains(TestTenants.A);
    assertThat(MDC.get("tenantId")).isEqualTo(TestTenants.A.toString());

    interceptor.afterCompletion(request, response, new Object(), null);
    assertThat(TenantContext.currentTenant()).isEmpty();
    assertThat(MDC.get("tenantId")).isNull();
  }

  // @req TEN-011
  @Test
  void missingInvalidUnknownOrInactiveCarrierAllGiveTheSameError() {
    AtomicReference<String> message = new AtomicReference<>();
    for (Map<String, Object> claims : List.<Map<String, Object>>of(
        Map.of(),
        Map.of("tenant_id", "não-é-uuid"),
        Map.of("tenant_id", "1-1-1-1-1"),
        Map.of("tenant_id", 42),
        Map.of("tenant_id", "11111111-1111-4111-8111-111111111111"),
        Map.of("tenant_id", TestTenants.INACTIVE.toString()))) {
      authenticate(claims);

      assertThatThrownBy(() -> interceptor.preHandle(request, response, new Object()))
          .isInstanceOfSatisfying(TenantUnavailableException.class, e -> {
            message.compareAndSet(null, e.getMessage());
            assertThat(e.getMessage()).isEqualTo(message.get()).doesNotContain("1111", "não-é-uuid");
          });
      assertThat(TenantContext.currentTenant()).isEmpty();
    }
  }

  // @req TEN-011
  @Test
  void nonJwtAuthenticationHasNoCarrier() {
    SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("x", "y"));

    assertThatThrownBy(() -> interceptor.preHandle(request, response, new Object()))
        .isInstanceOf(TenantUnavailableException.class);
  }
}
