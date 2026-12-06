package com.logistics.logistics.shared.application;

/**
 * O usuário não tem transportadora ativa: claim ausente ou inválida, transportadora inexistente ou inativa
 * (TEN-011). A resposta é a mesma para todas as causas, e a mensagem nunca leva o valor recebido.
 */
public class TenantUnavailableException extends RuntimeException {

  public static final String USER_MESSAGE =
      "Seu usuário não está vinculado a uma transportadora ativa. Fale com o administrador.";

  public TenantUnavailableException() {
    super("Transportadora indisponível");
  }
}
