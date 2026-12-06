package com.logistics.logistics.tenant.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.tenant.application.CarrierRepositoryPort;
import com.logistics.logistics.tenant.application.DuplicateCnpjException;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;
import com.logistics.logistics.tenant.domain.Cnpj;

@Component
public class CarrierPersistenceAdapter implements CarrierRepositoryPort {

  private final CarrierJpaRepository repository;

  public CarrierPersistenceAdapter(CarrierJpaRepository repository) {
    this.repository = repository;
  }

  @Override
  public Carrier save(Carrier carrier) {
    if (carrier.cnpj() != null && repository.existsByCnpjAndIdNot(carrier.cnpj().digits(), carrier.id()))
      throw new DuplicateCnpjException();
    try {
      // saveAndFlush: a violação da constraint única (corrida entre dois cadastros) aparece aqui, e não no commit,
      // onde viraria 500 com a mensagem do banco (que traz o CNPJ) no log
      return toDomain(repository.saveAndFlush(toEntity(carrier)));
    } catch (DataIntegrityViolationException e) {
      throw new DuplicateCnpjException();
    }
  }

  @Override
  public Optional<Carrier> findById(UUID id) {
    return repository.findById(id).map(CarrierPersistenceAdapter::toDomain);
  }

  @Override
  public PageResult<Carrier> findAll(CarrierStatus status, int page, int size) {
    PageRequest pageable = PageRequest.of(page, size, Sort.by("name", "id"));
    Page<CarrierEntity> result = status == null ? repository.findAll(pageable) : repository.findByStatus(status, pageable);
    return new PageResult<>(result.map(CarrierPersistenceAdapter::toDomain).getContent(),
        result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
  }

  private static CarrierEntity toEntity(Carrier carrier) {
    CarrierEntity entity = new CarrierEntity();
    entity.setId(carrier.id());
    entity.setName(carrier.name());
    entity.setCnpj(carrier.cnpj() == null ? null : carrier.cnpj().digits());
    entity.setStatus(carrier.status());
    entity.setCreatedAt(carrier.createdAt());
    entity.setUpdatedAt(carrier.updatedAt());
    return entity;
  }

  private static Carrier toDomain(CarrierEntity entity) {
    return new Carrier(entity.getId(), entity.getName(), entity.getCnpj() == null ? null : new Cnpj(entity.getCnpj()),
        entity.getStatus(), entity.getCreatedAt(), entity.getUpdatedAt());
  }
}
