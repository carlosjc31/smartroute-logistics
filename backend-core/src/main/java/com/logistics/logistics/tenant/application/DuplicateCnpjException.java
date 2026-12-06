package com.logistics.logistics.tenant.application;

import com.logistics.logistics.shared.domain.DomainException;

/** TEN-002: o CNPJ identifica a transportadora. A mensagem não repete o CNPJ. */
public class DuplicateCnpjException extends DomainException {
  public DuplicateCnpjException() {
    super("Já existe uma transportadora com este CNPJ");
  }
}
