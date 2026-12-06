package com.logistics.logistics.audit.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.logistics.logistics.api.dto.AuditActionDTO;
import com.logistics.logistics.audit.AuditAction;

class AuditApiMapperTest {

  /**
   * As ações de viagem são as que a API publica (histórico de viagem). As de transportadora (spec 005) só são
   * gravadas: a leitura delas é uma questão em aberto da spec, e entra no contrato junto com a rota.
   */
  @Test
  void auditActionHasTheSameValuesInTheContractAndInTheModule() {
    List<AuditAction> published = Arrays.stream(AuditAction.values())
        .filter(action -> action.name().startsWith("TRIP_")).toList();
    assertThat(Arrays.stream(AuditActionDTO.values()).map(Enum::name))
        .containsExactlyInAnyOrderElementsOf(published.stream().map(Enum::name).toList());
    for (AuditAction action : published) {
      assertThat(AuditApiMapper.toDto(action).name()).isEqualTo(action.name());
    }
  }
}
