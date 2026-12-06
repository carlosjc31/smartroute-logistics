package com.logistics.logistics.shared.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.logistics.logistics.shared.application.TenantUnavailableException;

class TenantContextTest {

  private static final UUID A = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
  private static final UUID B = UUID.fromString("0b000000-0000-4000-8000-00000000000b");

  private final TenantContextAdapter port = new TenantContextAdapter();

  @AfterEach
  void clear() {
    TenantContext.clear();
  }

  // @req TEN-010
  @Test
  void portReturnsOnlyTheTenantSetInTheContext() {
    TenantContext.set(A);

    assertThat(port.requireTenant()).isEqualTo(A);
  }

  // @req TEN-011
  @Test
  void portRefusesWhenThereIsNoTenant() {
    assertThatThrownBy(port::requireTenant).isInstanceOf(TenantUnavailableException.class);

    TenantContext.enterPlatformScope();
    assertThat(TenantContext.isPlatformScope()).isTrue();
    assertThatThrownBy(port::requireTenant).isInstanceOf(TenantUnavailableException.class);
  }

  // @req TEN-019
  @Test
  void runAsSwitchesTenantAndRestoresThePreviousOne() {
    TenantContext.set(A);

    UUID inside = TenantContext.callAs(B, () -> TenantContext.currentTenant().orElseThrow());

    assertThat(inside).isEqualTo(B);
    assertThat(TenantContext.currentTenant()).contains(A);
  }

  // @req TEN-019
  @Test
  void runAsWithoutPreviousContextLeavesNothingBehindEvenOnFailure() {
    assertThatThrownBy(() -> TenantContext.runAs(B, () -> {
      throw new IllegalStateException("falhou");
    })).isInstanceOf(IllegalStateException.class);

    assertThat(TenantContext.currentTenant()).isEmpty();
    assertThat(TenantContext.isPlatformScope()).isFalse();
  }
}
