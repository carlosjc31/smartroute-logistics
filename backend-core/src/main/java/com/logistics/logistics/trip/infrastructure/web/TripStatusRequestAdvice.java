package com.logistics.logistics.trip.infrastructure.web;

import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import com.logistics.logistics.shared.web.GlobalExceptionHandler;
import com.logistics.logistics.trip.application.TripNotFoundException;
import com.logistics.logistics.trip.application.TripService;

/**
 * TEN-014: na mudança de status, uma viagem que não existe na transportadora do usuário responde 404 mesmo com
 * corpo inválido. A validação do corpo roda antes do método do controller; aqui, só para {@code updateTripStatus},
 * o erro de corpo vira 404 se a viagem não for visível, e segue para o tratamento comum (400) se for. Assim o
 * corpo da requisição não revela se a viagem existe em outra transportadora.
 */
@RestControllerAdvice(assignableTypes = TripController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class TripStatusRequestAdvice {

  // ObjectProvider: as fatias de teste web carregam todo @ControllerAdvice, mesmo sem o caso de uso de viagens
  private final ObjectProvider<TripService> trips;
  private final GlobalExceptionHandler common;

  TripStatusRequestAdvice(ObjectProvider<TripService> trips, GlobalExceptionHandler common) {
    this.trips = trips;
    this.common = common;
  }

  @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
  ResponseEntity<Object> invalidBody(Exception e, HandlerMethod handler, WebRequest request) throws Exception {
    if ("updateTripStatus".equals(handler.getMethod().getName())) {
      UUID id = pathId(request);
      if (id != null) {
        try {
          trips.getObject().getTrip(id);
        } catch (TripNotFoundException notFound) {
          return ResponseEntity.status(HttpStatus.NOT_FOUND).body(GlobalExceptionHandler.notFound(notFound));
        }
      }
    }
    return common.handleException(e, request);
  }

  @SuppressWarnings("unchecked")
  private static UUID pathId(WebRequest request) {
    Map<String, String> variables = (Map<String, String>) request.getAttribute(
        HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, WebRequest.SCOPE_REQUEST);
    try {
      return variables == null || variables.get("id") == null ? null : UUID.fromString(variables.get("id"));
    } catch (IllegalArgumentException invalid) {
      return null;
    }
  }
}
