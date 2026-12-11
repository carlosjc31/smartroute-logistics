package com.logistics.logistics.tenant.application;

import java.util.LinkedHashMap;
import java.util.Map;

import com.logistics.logistics.tenant.domain.Carrier;

/** Estado auditado de uma transportadora (TEN-022): nome, CNPJ (se houver) e status. */
final class CarrierAuditSnapshot {

  private CarrierAuditSnapshot() {}

  static Map<String, Object> of(Carrier carrier) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("name", carrier.name());
    // Sem CNPJ, a chave fica de fora (o registro de auditoria não aceita valor nulo)
    if (carrier.cnpj() != null)
      state.put("cnpj", carrier.cnpj().digits());
    state.put("status", carrier.status().name());
    return state;
  }
}
