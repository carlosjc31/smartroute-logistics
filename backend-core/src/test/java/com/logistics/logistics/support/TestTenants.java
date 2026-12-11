package com.logistics.logistics.support;

import java.util.Set;
import java.util.UUID;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.tenant.TenantDirectory;
import com.logistics.logistics.tenant.application.CarrierRepositoryPort;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;

/** Transportadoras dos testes (ids sintéticos) e um {@link TenantDirectory} sem banco para os testes de fatia web. */
public final class TestTenants {

  /** Transportadora inicial criada pela V5. */
  public static final UUID INITIAL = UUID.fromString("00000000-0000-4000-8000-000000000001");
  public static final UUID A = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
  public static final UUID B = UUID.fromString("0b000000-0000-4000-8000-00000000000b");
  /** Existe, mas está INACTIVE. */
  public static final UUID INACTIVE = UUID.fromString("0c000000-0000-4000-8000-00000000000c");

  private static final Set<UUID> ACTIVE = Set.of(INITIAL, A, B);

  private TestTenants() {}

  /** Importe em testes {@code @WebMvcTest}: A, B e a inicial estão ativas; qualquer outra não. */
  @TestConfiguration(proxyBeanMethods = false)
  public static class ActiveDirectory {
    @Bean
    TenantDirectory tenantDirectory() {
      return tenantDirectoryForTests();
    }

    public TenantDirectory tenantDirectoryForTests() {
      return new TenantDirectory(new NoCarriers(), java.time.Duration.ZERO) {
        @Override
        public boolean isActive(UUID carrierId) {
          return carrierId != null && ACTIVE.contains(carrierId);
        }
      };
    }
  }

  private static final class NoCarriers implements CarrierRepositoryPort {
    @Override
    public Carrier save(Carrier carrier) {
      throw new UnsupportedOperationException();
    }

    @Override
    public java.util.Optional<Carrier> findById(UUID id) {
      return java.util.Optional.empty();
    }

    @Override
    public PageResult<Carrier> findAll(CarrierStatus status, int page, int size) {
      throw new UnsupportedOperationException();
    }
  }
}
