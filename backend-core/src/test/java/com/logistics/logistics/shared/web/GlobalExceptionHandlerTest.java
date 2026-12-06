package com.logistics.logistics.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;

import com.logistics.logistics.shared.application.TenantUnavailableException;
import com.logistics.logistics.shared.domain.InvalidFieldException;

class GlobalExceptionHandlerTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  // @req TEN-011
  @Test
  void tenantUnavailableIsForbiddenWithItsOwnTypeAndFixedMessage() {
    ProblemDetail problem = handler.handleTenantUnavailable(new TenantUnavailableException());

    assertThat(problem.getStatus()).isEqualTo(403);
    assertThat(problem.getType()).hasToString("urn:smartroute:problem:tenant-unavailable");
    assertThat(problem.getDetail())
        .isEqualTo("Seu usuário não está vinculado a uma transportadora ativa. Fale com o administrador.");
  }

  // @req TEN-002
  @Test
  void invalidFieldBecomesBadRequestWithFieldError() {
    ProblemDetail problem = handler.handleInvalidField(new InvalidFieldException("cnpj", "CNPJ inválido"));

    assertThat(problem.getStatus()).isEqualTo(400);
    assertThat(problem.getProperties()).containsEntry("errors", Map.of("cnpj", "CNPJ inválido"));
  }
}
