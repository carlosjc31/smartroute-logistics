package com.logistics.logistics.shared.tenant;

import java.lang.reflect.Method;

import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.StaticMethodMatcherPointcutAdvisor;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.lang.NonNull;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Ouvintes de evento rodam na transportadora do evento (TEN-019, ADR 0010).
 *
 * <p>Vale para métodos com {@code @ApplicationModuleListener}, {@code @TransactionalEventListener} ou
 * {@code @EventListener} cujo primeiro parâmetro é um {@link TenantScopedEvent}. A ordem importa: este advisor tem
 * precedência máxima, então envolve o {@code TransactionInterceptor} e define a transportadora antes de a
 * transação do ouvinte abrir (é quando a conexão sai do pool e recebe {@code app.tenant_id}). O {@code @Async}
 * vem antes de todos, então este código já roda na thread do ouvinte.
 */
public class TenantEventListenerAdvisor extends StaticMethodMatcherPointcutAdvisor {

  public TenantEventListenerAdvisor() {
    setAdvice((MethodInterceptor) invocation -> {
      TenantScopedEvent event = (TenantScopedEvent) invocation.getArguments()[0];
      if (event == null || event.tenantId() == null)
        return invocation.proceed();
      Object[] result = new Object[1];
      Throwable[] failure = new Throwable[1];
      TenantContext.runAs(event.tenantId(), () -> {
        try {
          result[0] = invocation.proceed();
        } catch (Throwable e) {
          failure[0] = e;
        }
      });
      if (failure[0] != null)
        throw failure[0];
      return result[0];
    });
    setOrder(Ordered.HIGHEST_PRECEDENCE);
  }

  @Override
  public boolean matches(@NonNull Method method, @NonNull Class<?> targetClass) {
    Method specific = AopUtils.getMostSpecificMethod(method, targetClass);
    Class<?>[] parameters = specific.getParameterTypes();
    return parameters.length >= 1
        && TenantScopedEvent.class.isAssignableFrom(parameters[0])
        && (AnnotatedElementUtils.hasAnnotation(specific, TransactionalEventListener.class)
            || AnnotatedElementUtils.hasAnnotation(specific, EventListener.class));
  }
}
