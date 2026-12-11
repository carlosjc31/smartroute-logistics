package com.logistics.logistics.tenant.domain;

import com.logistics.logistics.shared.domain.InvalidFieldException;

/**
 * CNPJ com 14 dígitos e dígitos verificadores corretos. Aceita a forma com máscara ({@code 11.222.333/0001-81}) e
 * guarda só os dígitos. As mensagens nunca repetem o valor recebido.
 */
public record Cnpj(String digits) {

  private static final int[] FIRST_WEIGHTS = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
  private static final int[] SECOND_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

  public Cnpj {
    if (digits == null || !digits.matches("\\d{14}"))
      throw invalid();
    if (digits.chars().distinct().count() == 1)
      throw invalid();
    if (checkDigit(digits, FIRST_WEIGHTS) != digits.charAt(12) - '0'
        || checkDigit(digits, SECOND_WEIGHTS) != digits.charAt(13) - '0')
      throw invalid();
  }

  /** Aceita só dígitos ou a máscara {@code 00.000.000/0000-00}. */
  public static Cnpj parse(String value) {
    if (value == null || !value.matches("\\d{14}|\\d{2}\\.\\d{3}\\.\\d{3}/\\d{4}-\\d{2}"))
      throw invalid();
    return new Cnpj(value.replaceAll("\\D", ""));
  }

  private static int checkDigit(String digits, int[] weights) {
    int sum = 0;
    for (int i = 0; i < weights.length; i++)
      sum += (digits.charAt(i) - '0') * weights[i];
    int rest = sum % 11;
    return rest < 2 ? 0 : 11 - rest;
  }

  private static InvalidFieldException invalid() {
    return new InvalidFieldException("cnpj", "CNPJ inválido: informe 14 dígitos com os dígitos verificadores corretos");
  }

  @Override
  public String toString() {
    // Evita que o CNPJ apareça em log por acidente (pode identificar um MEI)
    return "Cnpj[***]";
  }
}
