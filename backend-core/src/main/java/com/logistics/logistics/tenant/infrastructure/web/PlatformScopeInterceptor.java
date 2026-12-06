package com.logistics.logistics.tenant.infrastructure.web;

import org.springframework.lang.NonNull;
import org.springframework.web.servlet.HandlerInterceptor;

import com.logistics.logistics.shared.tenant.TenantContext;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rotas da plataforma ({@code /api/v1/carriers}): sem transportadora, em escopo de plataforma. O banco só aceita,
 * nesse escopo, a auditoria da própria transportadora alterada, e não mostra viagens nem auditoria (TEN-017).
 */
public class PlatformScopeInterceptor implements HandlerInterceptor {

  @Override
  public boolean preHandle(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
      @NonNull Object handler) {
    TenantContext.enterPlatformScope();
    return true;
  }

  @Override
  public void afterCompletion(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
      @NonNull Object handler, Exception ex) {
    TenantContext.clear();
  }
}
