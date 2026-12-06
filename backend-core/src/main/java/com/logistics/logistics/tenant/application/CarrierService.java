package com.logistics.logistics.tenant.application;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.logistics.logistics.audit.AuditAction;
import com.logistics.logistics.audit.AuditService;
import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.tenant.TenantDirectory;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;
import com.logistics.logistics.tenant.domain.Cnpj;

/** Cadastro de transportadoras pela plataforma (spec 005, TEN-001 a TEN-004), auditado na mesma transação. */
@Service
public class CarrierService {

  private final CarrierRepositoryPort carriers;
  private final AuditService audit;
  private final TenantDirectory directory;
  private final Clock clock;

  public CarrierService(CarrierRepositoryPort carriers, AuditService audit, TenantDirectory directory, Clock clock) {
    this.carriers = carriers;
    this.audit = audit;
    this.directory = directory;
    this.clock = clock;
  }

  /** @param cnpj opcional, com ou sem máscara */
  @Transactional
  public Carrier create(String name, String cnpj) {
    Carrier carrier = Carrier.create(name, cnpj == null ? null : Cnpj.parse(cnpj), OffsetDateTime.now(clock));
    Carrier saved = carriers.save(carrier);
    audit.recordCarrierChange(AuditAction.CARRIER_CREATED, saved.id(), null, CarrierAuditSnapshot.of(saved));
    return saved;
  }

  @Transactional(readOnly = true)
  public Carrier get(UUID id) {
    return carriers.findById(id).orElseThrow(() -> new CarrierNotFoundException(id));
  }

  @Transactional(readOnly = true)
  public PageResult<Carrier> list(CarrierStatus status, int page, int size) {
    return carriers.findAll(status, page, size);
  }

  /** TEN-004: desativar não apaga nada; os usuários perdem o acesso em até 60 s (TEN-012). */
  @Transactional
  public Carrier changeStatus(UUID id, CarrierStatus target) {
    Carrier current = get(id);
    Carrier saved = carriers.save(current.changeStatus(target, OffsetDateTime.now(clock)));
    audit.recordCarrierChange(AuditAction.CARRIER_STATUS_CHANGED, saved.id(), CarrierAuditSnapshot.of(current),
        CarrierAuditSnapshot.of(saved));
    invalidateAfterCommit(saved.id());
    return saved;
  }

  /** Depois do commit: antes dele, outra requisição poderia recarregar e guardar o status antigo por 30 s. */
  private void invalidateAfterCommit(UUID id) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      directory.invalidate(id);
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCommit() {
        directory.invalidate(id);
      }
    });
  }
}
