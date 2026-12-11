package com.logistics.logistics.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.test.context.support.WithSecurityContext;
import org.springframework.security.test.context.support.WithSecurityContextFactory;

/** Usuário autenticado por JWT com perfis e a claim {@code tenant_id} (transportadora A por padrão). */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@WithSecurityContext(factory = WithTenantUser.Factory.class)
public @interface WithTenantUser {

  String username() default "ana.despacho";

  String[] roles() default {"DISPATCHER"};

  /** Vazio: token sem a claim. */
  String tenantId() default "0a000000-0000-4000-8000-00000000000a";

  class Factory implements WithSecurityContextFactory<WithTenantUser> {
    @Override
    public SecurityContext createSecurityContext(WithTenantUser user) {
      Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
          .subject(user.username()).claim("preferred_username", user.username())
          .claim("realm_access", Map.of("roles", List.of(user.roles())))
          .claims(claims -> {
            if (!user.tenantId().isEmpty())
              claims.put("tenant_id", user.tenantId());
          })
          .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
      List<SimpleGrantedAuthority> authorities = Arrays.stream(user.roles())
          .map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
      SecurityContext context = SecurityContextHolder.createEmptyContext();
      context.setAuthentication(new JwtAuthenticationToken(jwt, authorities));
      return context;
    }
  }
}
