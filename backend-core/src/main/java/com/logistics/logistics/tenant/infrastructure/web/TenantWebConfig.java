package com.logistics.logistics.tenant.infrastructure.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.logistics.logistics.tenant.TenantDirectory;

/**
 * Toda rota de {@code /api/**} exige transportadora ativa, menos as da plataforma ({@code /api/v1/carriers}). Assim
 * as rotas novas de outros módulos ganham a checagem sem entrar numa lista, e este módulo não conhece as URLs deles.
 */
@Configuration
public class TenantWebConfig implements WebMvcConfigurer {

  static final String PLATFORM_ROUTES = "/api/v1/carriers/**";

  private final TenantDirectory directory;

  public TenantWebConfig(TenantDirectory directory) {
    this.directory = directory;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(new TenantResolutionInterceptor(directory))
        .addPathPatterns("/api/**")
        .excludePathPatterns("/api/v1/carriers", PLATFORM_ROUTES);
    registry.addInterceptor(new PlatformScopeInterceptor())
        .addPathPatterns("/api/v1/carriers", PLATFORM_ROUTES);
  }
}
