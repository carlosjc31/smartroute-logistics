package com.logistics.logistics.tenant.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.logistics.logistics.shared.domain.InvalidFieldException;

class CarrierTest {

  private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 6, 10, 0, 0, 0, ZoneOffset.UTC);

  // @req TEN-001
  @Test
  void newCarrierIsActive() {
    Carrier carrier = Carrier.create("Rápido Sul Ltda", Cnpj.parse("11.222.333/0001-81"), NOW);

    assertThat(carrier.status()).isEqualTo(CarrierStatus.ACTIVE);
    assertThat(carrier.cnpj().digits()).isEqualTo("11222333000181");
    assertThat(carrier.createdAt()).isEqualTo(NOW);
  }

  // @req TEN-001
  @Test
  void cnpjIsOptionalAndNameMayHave120Characters() {
    assertThat(Carrier.create("x".repeat(120), null, NOW).cnpj()).isNull();
  }

  // @req TEN-002
  @ParameterizedTest
  @ValueSource(strings = {"", " Rápido", "Rápido ", "   "})
  void rejectsEmptyOrPaddedNameOnTheNameField(String name) {
    assertThatThrownBy(() -> Carrier.create(name, null, NOW))
        .isInstanceOfSatisfying(InvalidFieldException.class, e -> assertThat(e.field()).isEqualTo("name"));
  }

  // @req TEN-002
  @Test
  void rejectsNameLongerThan120() {
    assertThatThrownBy(() -> Carrier.create("x".repeat(121), null, NOW)).isInstanceOf(InvalidFieldException.class);
  }

  // @req TEN-004
  @Test
  void changesStatusBothWaysKeepingTheData() {
    Carrier active = Carrier.create("Rápido Sul Ltda", null, NOW);
    OffsetDateTime later = NOW.plusHours(1);

    Carrier inactive = active.changeStatus(CarrierStatus.INACTIVE, later);
    Carrier reactivated = inactive.changeStatus(CarrierStatus.ACTIVE, later.plusHours(1));

    assertThat(inactive.status()).isEqualTo(CarrierStatus.INACTIVE);
    assertThat(inactive.updatedAt()).isEqualTo(later);
    assertThat(inactive.name()).isEqualTo(active.name());
    assertThat(inactive.createdAt()).isEqualTo(NOW);
    assertThat(reactivated.isActive()).isTrue();
  }

  // @req TEN-004
  @Test
  void changingToTheCurrentStatusIsRefused() {
    Carrier active = Carrier.create("Rápido Sul Ltda", null, NOW);

    assertThatThrownBy(() -> active.changeStatus(CarrierStatus.ACTIVE, NOW))
        .isInstanceOf(CarrierStatusUnchangedException.class);
  }
}
