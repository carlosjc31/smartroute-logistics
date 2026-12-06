package com.logistics.logistics.shared.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.transaction.interceptor.BeanFactoryTransactionAttributeSourceAdvisor;
import org.springframework.transaction.support.TransactionTemplate;

import com.logistics.logistics.support.TestTenants;

import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

/**
 * TEN-019: um {@code @ApplicationModuleListener} real (assíncrono, transação nova, pelo outbox) roda na
 * transportadora do evento, e a conexão da transação dele já sai do pool com {@code app.tenant_id} gravado. O
 * banco embarcado ignora a RLS (superusuário), então o teste lê a variável de sessão; a prova com RLS de verdade
 * está no {@code TenantIsolationIT}.
 */
@SpringBootTest
@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@Import(TenantEventListenerTest.SessionRecordingListener.class)
class TenantEventListenerTest {

  record SomethingHappened(UUID id, UUID tenantId) implements TenantScopedEvent {}

  @Autowired ApplicationEventPublisher events;
  @Autowired TransactionTemplate transactions;
  @Autowired SessionRecordingListener listener;
  @Autowired JdbcTemplate jdbc;

  // @req TEN-019
  @Test
  void listenerTransactionOpensWithTheEventsCarrier() {
    UUID id = UUID.randomUUID();

    // Publicado como numa requisição da transportadora A; o ouvinte roda depois do commit, em outra thread
    TenantContext.runAs(TestTenants.A, () -> transactions.executeWithoutResult(
        status -> events.publishEvent(new SomethingHappened(id, TestTenants.B))));

    await().atMost(Duration.ofSeconds(10)).until(() -> listener.sessions().containsKey(id));
    // A transportadora vem do evento (B), não de quem publicou (A) nem do vazio
    assertThat(listener.sessions().get(id)).isEqualTo(TestTenants.B.toString());
  }

  // @req TEN-019
  @Test
  void carrierSetInsideAnOpenTransactionComesTooLate() {
    // Premissa do ADR 0010: a conexão sai do pool quando a transação abre, então runAs dentro dela não vale
    String inside = transactions.execute(status -> TenantContext.callAs(TestTenants.A,
        () -> jdbc.queryForObject("SELECT current_setting('app.tenant_id', true)", String.class)));

    assertThat(inside).isEmpty();
  }

  // @req TEN-019
  @Test
  void carrierAdviceWrapsTheListenersTransaction() {
    List<Class<?>> chain = Arrays.stream(((Advised) listener).getAdvisors()).<Class<?>>map(Object::getClass).toList();

    int tenant = chain.indexOf(TenantEventListenerAdvisor.class);
    int transaction = chain.indexOf(BeanFactoryTransactionAttributeSourceAdvisor.class);
    assertThat(tenant).isNotNegative();
    assertThat(transaction).isGreaterThan(tenant);
  }

  @TestComponent
  static class SessionRecordingListener {
    private final Map<UUID, String> sessions = new ConcurrentHashMap<>();
    private final JdbcTemplate jdbc;

    SessionRecordingListener(JdbcTemplate jdbc) {
      this.jdbc = jdbc;
    }

    @ApplicationModuleListener
    void on(SomethingHappened event) {
      // A conexão da transação do ouvinte: a variável foi gravada quando ela saiu do pool
      sessions.put(event.id(), jdbc.queryForObject("SELECT current_setting('app.tenant_id', true)", String.class));
    }

    public Map<UUID, String> sessions() {
      return sessions;
    }
  }
}
