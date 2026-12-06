package com.logistics.logistics.shared.web;

import java.net.URI;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.logistics.logistics.shared.application.DependencyUnavailableException;
import com.logistics.logistics.shared.application.NotFoundException;
import com.logistics.logistics.shared.application.TenantUnavailableException;
import com.logistics.logistics.shared.domain.DomainException;
import com.logistics.logistics.shared.domain.InvalidFieldException;

import jakarta.validation.ConstraintViolationException;

/** Converte exceções em respostas RFC 7807 (application/problem+json). */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  /** {@code type} do 403 de usuário sem transportadora ativa (contrato, resposta Forbidden). */
  public static final URI TENANT_UNAVAILABLE = URI.create("urn:smartroute:problem:tenant-unavailable");

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(NotFoundException.class)
  ProblemDetail handleNotFound(NotFoundException e) {
    return notFound(e);
  }

  /** Corpo do 404, também usado por quem precisa responder "não encontrado" antes de outro erro (TEN-014). */
  public static ProblemDetail notFound(NotFoundException e) {
    return problem(HttpStatus.NOT_FOUND, "Recurso não encontrado", e.getMessage());
  }

  @ExceptionHandler(DomainException.class)
  ProblemDetail handleDomainRule(DomainException e) {
    return problem(HttpStatus.CONFLICT, "Regra de negócio violada", e.getMessage());
  }

  /** Regra de domínio sobre um campo de entrada: mesmo formato da validação do contrato (400 com errors). */
  @ExceptionHandler(InvalidFieldException.class)
  ProblemDetail handleInvalidField(InvalidFieldException e) {
    ProblemDetail body = problem(HttpStatus.BAD_REQUEST, "Dados inválidos", "Um ou mais campos são inválidos.");
    body.setProperty("errors", Map.of(e.field(), e.getMessage()));
    return body;
  }

  /** TEN-011: a mesma resposta para claim ausente, inválida, transportadora inexistente ou inativa. */
  @ExceptionHandler(TenantUnavailableException.class)
  ProblemDetail handleTenantUnavailable(TenantUnavailableException e) {
    ProblemDetail body = problem(HttpStatus.FORBIDDEN, "Transportadora indisponível",
        TenantUnavailableException.USER_MESSAGE);
    body.setType(TENANT_UNAVAILABLE);
    return body;
  }

  @ExceptionHandler(IllegalArgumentException.class)
  ProblemDetail handleInvalidInput(IllegalArgumentException e) {
    return problem(HttpStatus.BAD_REQUEST, "Dados inválidos", e.getMessage());
  }

  /**
   * Parâmetro de rota ou de query fora do contrato (por exemplo {@code size=500}). As interfaces geradas
   * têm {@code @Validated}, então a validação dos parâmetros vem do proxy de método. O valor recebido não
   * volta na resposta: pode ser a busca de geocodificação (LGPD).
   */
  @ExceptionHandler(ConstraintViolationException.class)
  ProblemDetail handleInvalidParameter(ConstraintViolationException e) {
    return problem(HttpStatus.BAD_REQUEST, "Dados inválidos", "Um ou mais parâmetros são inválidos.");
  }

  @ExceptionHandler(DependencyUnavailableException.class)
  ProblemDetail handleDependencyUnavailable(DependencyUnavailableException e) {
    // Só o tipo da causa: a mensagem do RestClient traz a URL, que pode conter dados pessoais (LGPD)
    log.warn("{} indisponível: {}", e.dependency(),
        e.getCause() == null ? "sem causa" : e.getCause().getClass().getName());
    return problem(HttpStatus.SERVICE_UNAVAILABLE, "Serviço indisponível", e.userMessage());
  }

  @ExceptionHandler(Exception.class)
  ProblemDetail handleUnexpected(Exception e) {
    log.error("Erro inesperado", e);
    return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Erro interno", "Ocorreu um erro inesperado.");
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(@NonNull MethodArgumentNotValidException ex,
      @NonNull HttpHeaders headers, @NonNull HttpStatusCode status, @NonNull WebRequest request) {
    ProblemDetail body = problem(HttpStatus.BAD_REQUEST, "Dados inválidos", "Um ou mais campos são inválidos.");
    Map<String, String> errors = ex.getBindingResult().getFieldErrors().stream()
        .collect(Collectors.toMap(FieldError::getField,
            error -> error.getDefaultMessage() == null ? "inválido" : error.getDefaultMessage(),
            (first, second) -> first));
    body.setProperty("errors", errors);
    return ResponseEntity.badRequest().body(body);
  }

  private static ProblemDetail problem(HttpStatus status, String title, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(title);
    return problem;
  }
}
