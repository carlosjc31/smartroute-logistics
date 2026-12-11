package com.logistics.logistics.tenant.infrastructure.web;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.servlet.HandlerInterceptor;

import com.logistics.logistics.shared.application.TenantUnavailableException;
import com.logistics.logistics.shared.tenant.TenantContext;
import com.logistics.logistics.tenant.TenantDirectory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Define a transportadora da requisição a partir da claim {@code tenant_id} do token, e só dela (TEN-010).
 *
 * <p>Roda depois da cadeia do Spring Security: quem não tem o perfil da rota já recebeu o 403 comum (TEN-011). Claim
 * ausente, valor que não é UUID, transportadora inexistente ou inativa dão a mesma resposta
 * ({@link TenantUnavailableException}). Preenche o MDC {@code tenantId} para os logs (TEN-040) e limpa tudo no fim.
 */
public class TenantResolutionInterceptor implements HandlerInterceptor {

  public static final String TENANT_CLAIM = "tenant_id";
  static final String MDC_KEY = "tenantId";

  private final TenantDirectory directory;

  public TenantResolutionInterceptor(TenantDirectory directory) {
    this.directory = directory;
  }

  @Override
  public boolean preHandle(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
      @NonNull Object handler) {
    UUID tenantId = tenantClaim(SecurityContextHolder.getContext().getAuthentication())
        .filter(directory::isActive)
        .orElseThrow(TenantUnavailableException::new);
    TenantContext.set(tenantId);
    MDC.put(MDC_KEY, tenantId.toString());
    return true;
  }

  @Override
  public void afterCompletion(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
      @NonNull Object handler, Exception ex) {
    TenantContext.clear();
    MDC.remove(MDC_KEY);
  }

  static Optional<UUID> tenantClaim(Authentication authentication) {
    if (!(authentication instanceof JwtAuthenticationToken jwt))
      return Optional.empty();
    Object value = jwt.getToken().getClaims().get(TENANT_CLAIM);
    if (!(value instanceof String text))
      return Optional.empty();
    try {
      UUID id = UUID.fromString(text);
      // UUID.fromString aceita formas abreviadas ("1-1-1-1-1"); só a forma canônica vale
      return id.toString().equalsIgnoreCase(text) ? Optional.of(id) : Optional.empty();
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
