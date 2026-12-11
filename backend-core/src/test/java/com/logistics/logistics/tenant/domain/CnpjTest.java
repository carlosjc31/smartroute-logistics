package com.logistics.logistics.tenant.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.logistics.logistics.shared.domain.InvalidFieldException;

class CnpjTest {

  // @req TEN-001
  @Test
  void acceptsMaskedOrDigitsOnlyAndKeepsDigits() {
    assertThat(Cnpj.parse("11.222.333/0001-81").digits()).isEqualTo("11222333000181");
    assertThat(Cnpj.parse("11222333000181").digits()).isEqualTo("11222333000181");
  }

  // @req TEN-002
  @ParameterizedTest
  @ValueSource(strings = {"11222333000182", "11222333000191", "1122233300018", "112223330001811",
      "11.222.333/0001-8", "11-222-333-0001-81", "00000000000000", "abcdefghijklmn", ""})
  void rejectsWrongCheckDigitsOrFormatOnTheCnpjField(String value) {
    assertThatThrownBy(() -> Cnpj.parse(value))
        .isInstanceOfSatisfying(InvalidFieldException.class, e -> {
          assertThat(e.field()).isEqualTo("cnpj");
          assertThat(e.getMessage()).doesNotContain(value.isEmpty() ? "\0" : value);
        });
  }

  // @req TEN-002
  @Test
  void neverPrintsTheValue() {
    assertThat(Cnpj.parse("11222333000181")).hasToString("Cnpj[***]");
  }
}
