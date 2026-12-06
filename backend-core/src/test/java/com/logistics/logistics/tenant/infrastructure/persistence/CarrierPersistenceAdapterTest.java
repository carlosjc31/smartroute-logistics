package com.logistics.logistics.tenant.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.tenant.application.DuplicateCnpjException;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;
import com.logistics.logistics.tenant.domain.Cnpj;
import com.logistics.logistics.tenant.support.TestCnpjs;

import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

/** Contexto completo com PostgreSQL embarcado: Flyway (V5) + mapeamento JPA, com commit de verdade. */
@SpringBootTest
@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
class CarrierPersistenceAdapterTest {

  private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 6, 10, 0, 0, 0, ZoneOffset.UTC);

  @Autowired CarrierPersistenceAdapter adapter;
  @Autowired JdbcTemplate jdbc;

  // @req TEN-001, TEN-002
  @Test
  void storesCnpjDigitsOnlyAndRefusesDuplicateCnpj() {
    String cnpj = TestCnpjs.random();
    Carrier first = adapter.save(Carrier.create("Rápido Sul Ltda", Cnpj.parse(cnpj), NOW));

    assertThat(jdbc.queryForObject("select cnpj from tenant.carriers where id = ?", String.class, first.id()))
        .isEqualTo(cnpj);
    assertThatThrownBy(() -> adapter.save(Carrier.create("Outra", new Cnpj(cnpj), NOW)))
        .isInstanceOf(DuplicateCnpjException.class);
    // O mesmo CNPJ na própria transportadora (mudança de status) não é duplicidade
    assertThat(adapter.save(first.changeStatus(CarrierStatus.INACTIVE, NOW.plusMinutes(1))).status())
        .isEqualTo(CarrierStatus.INACTIVE);
  }

  // @req TEN-002
  @Test
  void repeatedNamesAreAllowed() {
    Carrier a = adapter.save(Carrier.create("Nome Repetido", null, NOW));
    Carrier b = adapter.save(Carrier.create("Nome Repetido", null, NOW));

    assertThat(a.id()).isNotEqualTo(b.id());
  }

  // @req TEN-003
  @Test
  void listsByNameWithStatusFilterAndFindsById() {
    String prefix = "zz-" + UUID.randomUUID() + "-";
    adapter.save(Carrier.create(prefix + "c", null, NOW));
    Carrier a = adapter.save(Carrier.create(prefix + "a", null, NOW));
    adapter.save(Carrier.create(prefix + "b", null, NOW).changeStatus(CarrierStatus.INACTIVE, NOW));

    PageResult<Carrier> all = adapter.findAll(null, 0, 100);
    assertThat(all.items()).extracting(Carrier::name).filteredOn(name -> name.startsWith(prefix))
        .containsExactly(prefix + "a", prefix + "b", prefix + "c");
    assertThat(adapter.findAll(CarrierStatus.INACTIVE, 0, 100).items()).extracting(Carrier::name)
        .contains(prefix + "b").doesNotContain(prefix + "a", prefix + "c");
    assertThat(adapter.findById(a.id())).contains(a);
    assertThat(adapter.findById(UUID.randomUUID())).isEmpty();
  }

  // @req TEN-005
  @Test
  void initialCarrierExistsAndIsActive() {
    Carrier initial = adapter.findById(UUID.fromString("00000000-0000-4000-8000-000000000001")).orElseThrow();

    assertThat(initial.name()).isEqualTo("Transportadora inicial");
    assertThat(initial.cnpj()).isNull();
    assertThat(initial.isActive()).isTrue();
  }
}
