package com.logistics.logistics.shared.domain;

/**
 * Valor de um campo de entrada recusado por uma regra do domínio (por exemplo, o dígito verificador do CNPJ).
 * Vira 400 com {@code errors[field]}, no mesmo formato da validação do contrato. A mensagem nunca repete o valor.
 */
public class InvalidFieldException extends IllegalArgumentException {

  private final String field;

  public InvalidFieldException(String field, String message) {
    super(message);
    this.field = field;
  }

  public String field() {
    return field;
  }
}
