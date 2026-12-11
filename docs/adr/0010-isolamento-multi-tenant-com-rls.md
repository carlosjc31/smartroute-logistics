# 0010 — Isolamento multi-tenant por coluna `tenant_id` com Row-Level Security

- **Status:** Aceita
- **Data:** 2026-12-06
- **Specs e issues:** #36, `specs/005-multi-tenant`

## Contexto

A Fase 4 transforma o SmartRoute em plataforma para várias transportadoras. A constituição (art. 6.2)
exige que os dados de uma nunca sejam visíveis a outra, com Row-Level Security (RLS). A spec 005 pede
isolamento mesmo que uma consulta da aplicação esqueça o filtro (TEN-017).

A spec também decide que a transportadora vem de uma claim `tenant_id` do token do Keycloak. O backend é
um monólito modular com um único PostgreSQL (ADR 0004). As etapas 4.2 a 4.5 (frota, motoristas,
clientes, pedidos) vão herdar o mecanismo.

Duas armadilhas pesam na escolha:

- superusuários e papéis com `BYPASSRLS` ignoram a RLS;
- o dono de uma tabela também a ignora, a menos que se use `FORCE ROW LEVEL SECURITY`.

Hoje a aplicação se conecta com o `POSTGRES_USER` do compose, que é superusuário e dono de tudo.

## Decisão

1. **Uma base com coluna.** Toda tabela com dado de uma transportadora tem `tenant_id uuid not null`,
   com índices que começam por ela. Não usamos schema nem banco por tenant.
2. **A transportadora vem só da claim.** Um `HandlerInterceptor` do módulo `tenant`, aplicado a todo
   `/api/**` exceto as rotas de plataforma, lê o `tenant_id` do JWT. Ele roda depois da autorização por perfil, valida a transportadora (existe e está `ACTIVE`, com
   cache de 30 s) e a guarda em `shared.tenant.TenantContext`. Os módulos leem a transportadora pela
   porta `CurrentTenantPort`. Nada vindo do corpo, da query ou de cabeçalhos define a transportadora.
3. **Filtro duplo.**
   - As consultas da aplicação filtram por `tenant_id` de forma explícita (clareza e uso de índice).
   - O banco aplica políticas RLS com `tenant_id = app_security.current_tenant()`, que lê a variável de
     sessão `app.tenant_id`.
   - Sem a variável, as tabelas protegidas retornam zero linhas e recusam escrita.
4. **Variável definida em todo checkout do pool.** Um `DelegatingDataSource` executa `set_config(...)` a
   cada `getConnection()` com o valor atual do `TenantContext`, ou vazio. Como sempre sobrescreve, uma
   conexão reaproveitada não carrega a transportadora da requisição anterior. Consequência: o
   `TenantContext` precisa estar preenchido antes de a transação abrir, porque a conexão sai do pool no
   início da transação.
5. **Dois usuários de banco.**
   - O Flyway roda com o dono das tabelas.
   - A aplicação roda com um usuário de login membro do papel `smartroute_app` (`NOSUPERUSER`,
     `NOBYPASSRLS`, sem posse de tabelas), com permissões mínimas: a auditoria só tem `SELECT` e
     `INSERT`.
   - Não usamos `FORCE ROW LEVEL SECURITY`, para que o dono possa rodar backfills em migrations.
   - Um `DatabaseRoleGuard` impede a aplicação de subir com um usuário que ignoraria a RLS, consultando só
     o catálogo:
     - superusuário ou `BYPASSRLS`, mesmo alcançados por papel;
     - dono, ou membro do dono, de tabela com RLS.
   - Sem `ALTER DEFAULT PRIVILEGES`: cada migration faz o `GRANT` da tabela que cria.
   - O `RlsCoverageTest` falha se uma tabela com `tenant_id` estiver sem RLS e política.
6. **Escopo de plataforma.**
   - As rotas do `PLATFORM_ADMIN` rodam sem transportadora e com `app.platform_scope = on`.
   - Uma política de `INSERT` específica deixa gravar só a auditoria da transportadora alterada
     (`entity_type = 'CARRIER' AND entity_id = tenant_id`).
   - O cadastro de transportadoras e o outbox não têm RLS: não guardam dado operacional.
7. **Trabalho assíncrono.** Os eventos com tenant implementam `TenantScopedEvent`.
   - Um advisor do Spring AOP (`TenantEventListenerAdvisor`) de precedência máxima envolve os métodos com `@ApplicationModuleListener` ou
     `@TransactionalEventListener` que recebem esse tipo, e define o tenant **antes** da transação do
     ouvinte abrir. Ele já roda na thread assíncrona, porque o advisor do `@Async` vem primeiro.
   - Jobs agendados chamam `TenantContext.runAs(tenantId, ...)` **em volta** de um serviço
     `@Transactional`, nunca dentro dele.
   - Sem tenant, a RLS deixa o trabalho sem dados, o que falha de forma segura.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Schema por tenant | Migrations repetidas por tenant, `search_path` por requisição e custo que cresce a cada etapa da Fase 4 |
| Banco por tenant | Pool e credenciais por tenant; operação cara para uma pessoa mantenedora sem carga real |
| Só filtro na aplicação (Hibernate `@TenantId` ou filtros) | Uma consulta esquecida vaza dados; não cobre o `JdbcTemplate`; contraria a constituição (art. 6.2) |
| `SET LOCAL` por transação | Exige gancho em toda transação e deixa sem tenant as leituras fora de transação |
| `FORCE ROW LEVEL SECURITY` com a aplicação dona das tabelas | Uma credencial só para migrar e operar; backfills em migrations ficariam presos à RLS |
| Validar a transportadora num filtro do Spring Security | Rodaria antes da autorização por perfil e inverteria a ordem pedida em TEN-011 |

## Consequências

- **Positivas:** um esquecimento de filtro não vaza dado; um só banco e um só conjunto de migrations; as
  etapas 4.2+ só repetem o padrão (coluna, índice, política).
- **Negativas e custos:**
  - mais duas credenciais (usuário da aplicação e do Flyway);
  - volumes de desenvolvimento antigos precisam de um comando único;
  - os testes com o banco embarcado (superusuário) precisam de `SET ROLE` para exercitar a RLS;
  - o cache de status atrasa a desativação em até 30 s.
- **O que muda para quem desenvolve:**
  - tabela nova com dado de transportadora nasce com `tenant_id`, índice, política e `GRANT` na mesma
    migration (o `RlsCoverageTest` cobra);
  - evento consumido em outro módulo implementa `TenantScopedEvent`; job chama `runAs` fora da transação;
  - a aplicação nunca se conecta com o dono das tabelas.
