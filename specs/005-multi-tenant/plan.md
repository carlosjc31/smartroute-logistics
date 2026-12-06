# Plano técnico — 005 Multi-tenant (transportadoras)

Spec: [`spec.md`](spec.md) · ADR nova: [0010](../../docs/adr/0010-isolamento-multi-tenant-com-rls.md)

## Resumo da solução

Um módulo novo, `tenant`, cadastra as transportadoras (`tenant.carriers`) e diz se uma transportadora está
ativa, com um cache de 30 s. A transportadora da requisição vem só da claim `tenant_id`. Um interceptor
do Spring MVC a valida depois da autorização por perfil e a guarda em `shared.tenant.TenantContext`.
Viagens e auditoria ganham a coluna `tenant_id`, filtrada de forma explícita nas consultas. Por baixo, o
PostgreSQL aplica Row-Level Security, lendo uma variável de sessão (`app.tenant_id`) que a aplicação
define em toda conexão retirada do pool. A aplicação passa a se conectar com um papel de banco sem
`BYPASSRLS`, diferente do dono das tabelas, que roda o Flyway.

## Verificação da constituição

| Artigo | Atende? | Observação |
|---|---|---|
| 1 — Spec antes do código | Sim | Spec 005 aprovada pelo mantenedor (merge do #104 em 2026-12-06). Este PR muda o status para `approved`. |
| 2 — Contrato antes da implementação | Sim | O contrato está desenhado neste plano. T001 documenta o 403 e a T012 grava as rotas de carriers no mesmo commit do controller (o `ApiContractTest` exige igualdade), escrevendo o contrato primeiro. Só acréscimos, sem quebra. |
| 3 — Arquitetura | Sim | Módulo `tenant` hexagonal. Viagens e auditoria não dependem do `tenant`: leem a transportadora pela porta `shared.application.CurrentTenantPort`. O `tenant` usa só a API pública do `audit`. |
| 4 — Segurança por padrão | Sim | `/api/v1/carriers/**` com regra explícita só para `PLATFORM_ADMIN` e casos no `ApiSecurityTest`. Papel de banco novo sem senha padrão. |
| 5 — Privacidade (LGPD) | Sim, com pendência | Nome e CNPJ não vão para log. A retenção da transportadora desativada é questão em aberto e bloqueia produção, não a implementação (spec). O `docs/lgpd.md` é atualizado em T018. |
| 6 — Rastreabilidade, auditoria e tenant | Sim | Auditoria de transportadoras na mesma transação (TEN-022). Isolamento por filtro na consulta e por RLS (TEN-017). |
| 7 — Agentes de IA | Não se aplica | Sem agentes nesta etapa. Os agentes da Fase 6 herdam o `TenantContext`. |
| 8 — Qualidade | Sim | Testes por requisito (tabela abaixo). JaCoCo ≥ 80% mantido. |

## Módulos afetados

| Módulo | Mudança | API pública nova ou alterada |
|---|---|---|
| `tenant` (novo) | Cadastro de transportadoras, resolução e validação da transportadora da requisição, cache de status | `TenantDirectory.isActive(UUID)` (usado só dentro do próprio módulo na 4.1; fica público para as etapas 4.2+) |
| `trip` | `Trip` ganha `tenantId`; consultas filtram por transportadora; 404 antes de 400/409 na mudança de status | `TripCreated` e `TripStatusChanged` ganham `tenantId` (TEN-016) |
| `audit` | `AuditEntry` ganha `tenantId`; histórico filtra por transportadora; gravação da auditoria de transportadora | `AuditService.recordCarrierChange(...)` (novo); `AuditService.CARRIER`; `AuditAction.CARRIER_CREATED` e `CARRIER_STATUS_CHANGED` |
| `geocoding` | Chave do cache inclui a transportadora (questão em aberto, recomendação da spec) | Nenhuma |
| `shared` | `TenantContext` (holder), `CurrentTenantPort`, `TenantAwareDataSource`, `Roles.PLATFORM_ADMIN`, regras do `SecurityConfig`, guarda do papel de banco | `CurrentTenantPort`, `TenantContext.runAs(...)` |

Comunicação entre módulos:

- `trip`, `audit` e `geocoding` leem a transportadora pela porta `CurrentTenantPort` do `shared`, sem
  depender do `tenant`. O `shared` continua sem depender de módulo nenhum.
- O `tenant` chama `AuditService.recordCarrierChange` na mesma transação, como o `trip` já faz
  (ADR 0004, auditoria por chamada).
- O `tenant` registra o interceptor que valida a transportadora. A validação precisa do cadastro, que é
  dele, e ele só escreve no `TenantContext` do `shared`.
- Nenhum módulo lê `tenant.carriers` além do próprio `tenant`.

## Modelo de domínio

- `tenant.domain.Carrier` (record): `id`, `name`, `Cnpj cnpj` (opcional), `CarrierStatus status`,
  `createdAt`, `updatedAt`.
  - Invariantes: o nome tem 1 a 120 caracteres, sem espaços nas pontas (TEN-001, TEN-002). Um nome com
    espaço na ponta é recusado com 400, não aparado. O contrato já recusa pelo `pattern`, e o domínio
    repete a regra como defesa.
  - Erros de campo do domínio usam `shared.domain.InvalidFieldException(field, message)`, que o
    `GlobalExceptionHandler` transforma em 400 com `errors[field]`, no mesmo formato da Bean Validation.
    Por exemplo, o CNPJ com dígito verificador errado responde 400 com `errors.cnpj` (TEN-002).
  - `changeStatus(target, now)` lança `CarrierStatusUnchangedException` (`DomainException` → 409) se o
    alvo for o status atual (TEN-004).
- `tenant.domain.Cnpj` (record): aceita com ou sem máscara, guarda 14 dígitos e valida os dois dígitos
  verificadores. Recusa sequências repetidas (`00000000000000`).
- `CarrierStatus`: `ACTIVE` e `INACTIVE`, com transição livre entre os dois.
- `trip.domain.Trip` ganha `UUID tenantId` (obrigatório). `Trip.create` recebe o tenant, que vem da
  porta, nunca do comando (TEN-010).
- `shared.tenant.TenantId` não é criado: o UUID basta, e um tipo novo atravessaria todos os módulos sem
  ganho nesta etapa.

## Contrato

REST, em `contracts/api/openapi.yaml` (tag nova `carriers`, todas as rotas só para `PLATFORM_ADMIN`):

```yaml
/api/v1/carriers:
  post:   # TEN-001, TEN-002 · 201 + Location | 400 | 401 | 403 | 409
    requestBody: CarrierRequest { name: string(1..120, pattern '^\S(.*\S)?$'), cnpj?: string (pattern de 14 dígitos com ou sem máscara) }
  get:    # TEN-003 · 200 CarrierPage | 400 | 401 | 403
    parameters: status? (ACTIVE|INACTIVE), page (default 0), size (default 20, max 100)
/api/v1/carriers/{id}:
  get:    # TEN-003 · 200 Carrier | 401 | 403 | 404
/api/v1/carriers/{id}/status:
  patch:  # TEN-004 · 200 Carrier | 400 | 401 | 403 | 404 | 409
    requestBody: CarrierStatusUpdate { status: ACTIVE|INACTIVE }
```

- **`Carrier`:** `id`, `name`, `cnpj` (14 dígitos ou ausente), `status`, `createdAt`, `updatedAt`.
- **Validação do CNPJ:** o `pattern` do contrato só confere o formato. O dígito verificador é conferido no
  domínio (`InvalidFieldException("cnpj", ...)`) e responde 400 com `errors.cnpj` (TEN-002).
- **403 nas rotas de viagens, auditoria e geocodificação:** a descrição do `Forbidden` passa a citar o
  `type` `urn:smartroute:problem:tenant-unavailable` (TEN-011). Um exemplo novo mostra o corpo. O esquema
  não muda.
- **Ausência de `tenantId`:** nenhum DTO de viagem ganha `tenantId`. O cliente não vê nem envia a
  transportadora (TEN-010). O corpo de criação de viagem continua aceitando campos extras ignorados, como
  hoje, e o teste do cenário TEN-010 confirma que um `tenantId` no corpo não tem efeito.
- **Eventos:** `TripCreated(tripId, tenantId, status, departureTime, occurredAt)` e
  `TripStatusChanged(tripId, tenantId, previousStatus, status, occurredAt)`, os dois implementando
  `shared.tenant.TenantScopedEvent` (`UUID tenantId()`). Ainda não há consumidor (#43),
  e o outbox não tem publicação pendente em produção. Por isso a mudança de formato não exige migração
  das publicações.
- **Compatibilidade:** só acréscimos, então o `oasdiff` do CI deve passar. O frontend regenera
  `schema.d.ts`.

## Persistência

Três migrations novas. Nenhuma migration mergeada é editada.

- **`V5__tenant_carriers.sql`**
  - Cria `CREATE SCHEMA tenant` e a tabela `tenant.carriers`:
    - `id uuid pk`;
    - `name varchar(120) not null`;
    - `cnpj char(14) unique null`;
    - `status varchar(10) not null check (status in ('ACTIVE','INACTIVE'))`;
    - `created_at timestamptz not null` e `updated_at timestamptz not null`.
  - Cria o índice `(name, id)` para a listagem ordenada.
  - Insere a "Transportadora inicial" com o id fixo `00000000-0000-4000-8000-000000000001`. O id fixo
    permite que os usuários de desenvolvimento do realm apontem para ela.
- **`V6__tenant_id_on_trips_and_audit.sql`** (TEN-005)
  - Nas duas tabelas: `ADD COLUMN tenant_id uuid NOT NULL DEFAULT '00000000-0000-4000-8000-000000000001'`,
    seguido de `ALTER COLUMN tenant_id DROP DEFAULT`.
    - No PostgreSQL 11+ isso só altera metadados.
    - Não há `UPDATE`, e a trigger de imutabilidade da auditoria nunca é desligada.
    - O conteúdo dos registros não muda.
  - Índices:
    - cria `trip.trips (tenant_id, created_at DESC)` e `(tenant_id, status, created_at DESC)` para a
      listagem (TEN-041);
    - remove `idx_trips_created_at` e `idx_trips_status_created_at` (nomes conferidos na V2), que perdem
      o uso.
  - A auditoria mantém o `idx_audit_log_entity`, que já é seletivo por `entity_id`, e o filtro por tenant
    é aplicado sobre ele.
  - Sem FK entre schemas: o `trip` e o `audit` não leem `tenant.carriers` (ADR 0004). A integridade vem
    do `TenantContext`, que só aceita transportadora existente.
- **`V7__row_level_security.sql`** (TEN-017)
  - Papel de grupo `smartroute_app` (`NOLOGIN NOSUPERUSER NOBYPASSRLS`), criado se não existir. Recebe
    `USAGE` nos schemas e só as permissões que cada tabela precisa:
    - viagens: `SELECT, INSERT, UPDATE`;
    - auditoria: `SELECT, INSERT`;
    - carriers: `SELECT, INSERT, UPDATE`;
    - outbox: `SELECT, INSERT, UPDATE, DELETE`.
  - **Sem `ALTER DEFAULT PRIVILEGES`:** cada migration futura faz o `GRANT` da tabela que cria. Uma tabela
    esquecida fica inacessível à aplicação (falha segura), e não aberta.
  - Schema neutro `app_security`, com a função `app_security.current_tenant()`, que lê
    `NULLIF(current_setting('app.tenant_id', true), '')::uuid` (`STABLE`). As políticas de `trip` e
    `audit` não dependem do schema `tenant`.
  - `ENABLE ROW LEVEL SECURITY` em `trip.trips` e `audit.audit_log`. Sem `FORCE`: o dono das tabelas (o
    usuário do Flyway) fica fora da RLS e pode rodar backfills. A aplicação nunca usa esse usuário
    (guarda abaixo).
  - Política de viagens (`FOR ALL`): `USING (tenant_id = app_security.current_tenant())` e
    `WITH CHECK (tenant_id = app_security.current_tenant())`. Na prática:
    - um `UPDATE` de linha de outra transportadora afeta zero linhas, sem erro;
    - mudar o `tenant_id` da própria linha para outra transportadora falha no `WITH CHECK`.
  - Políticas de auditoria:
    - `SELECT` com `USING (tenant_id = app_security.current_tenant())`;
    - `INSERT` com `WITH CHECK (tenant_id = app_security.current_tenant() OR (current_setting('app.platform_scope', true) = 'on' AND entity_type = 'CARRIER' AND entity_id = tenant_id))`.
      É a exceção de TEN-017 para TEN-022: a conexão de plataforma só grava auditoria da própria
      transportadora alterada, e continua lendo zero linhas. Gravar auditoria `CARRIER` no escopo de uma
      transportadora também passa pela política, o que é inofensivo porque fica na própria
      transportadora.
  - `tenant.carriers` e `events.event_publication` ficam sem RLS (spec).
- **Usuários de banco:** veja a [ADR 0010](../../docs/adr/0010-isolamento-multi-tenant-com-rls.md).
  - **Dono:** o Flyway usa o dono das tabelas (`SPRING_FLYWAY_USER` e `SPRING_FLYWAY_PASSWORD`; no
    compose, o `POSTGRES_USER`).
  - **Aplicação:** usa um usuário de login membro de `smartroute_app` (`SPRING_DATASOURCE_USERNAME`).
  - **Quem faz cada coisa:**
    - **Compose:** `infra/postgres/init/10-app-user.sh` roda na criação do volume, antes do backend. Ele
      cria o papel de grupo `smartroute_app` e o usuário de login `${APP_DB_USER}`, com
      `${APP_DB_PASSWORD}` (sem valor padrão), e faz o `GRANT smartroute_app`. A V7 encontra o grupo
      pronto e só concede as permissões das tabelas.
    - **Volumes de desenvolvimento antigos:** um comando único, documentado em `docs/seguranca.md`, roda
      o mesmo script.
    - **Produção:** o DBA cria o usuário de login e o adiciona ao grupo, conforme o `docs/seguranca.md`.
      A V7 cria o grupo se ele ainda não existir.
  - **Datasource da aplicação:** a URL JDBC da aplicação ganha `logServerErrorDetail=false` e o logger
    `org.hibernate.engine.jdbc.spi.SqlExceptionHelper` fica em `OFF`, para que valores de constraint (como
    o CNPJ) não apareçam em log.
- **Variável de sessão:** o `TenantAwareDataSource` (um `DelegatingDataSource` no `shared`) executa
  `SELECT set_config('app.tenant_id', ?, false), set_config('app.platform_scope', ?, false)` a cada
  `getConnection()`, com o valor do `TenantContext`, ou `''` sem transportadora.
  - Como todo checkout sobrescreve os dois valores, uma conexão devolvida ao pool não vaza a
    transportadora para a próxima requisição.
  - **Regra central:** o `TenantContext` precisa estar preenchido **antes de a transação abrir**, porque o
    gerenciador de transação retira a conexão no início dela.
    - Em requisições, o interceptor do MVC roda antes do controller e das transações.
    - Em consumidores de evento, um aspecto cuida disso (TEN-019, abaixo).
- **Trabalho assíncrono (TEN-019):** os eventos com tenant implementam `TenantScopedEvent`.
  - `shared.tenant.TenantEventListenerAspect` envolve todo método anotado com `@ApplicationModuleListener`
    ou `@TransactionalEventListener` cujo primeiro argumento seja um `TenantScopedEvent`, e executa o
    método dentro de `TenantContext.runAs(event.tenantId(), ...)`.
  - **Por que o aspecto chega antes da transação:**
    - o advisor do `@Async` é inserido antes dos demais (`beforeExistingAdvisors`), então o aspecto já
      roda na thread assíncrona;
    - o aspecto tem `@Order(Ordered.HIGHEST_PRECEDENCE)`, então envolve o `TransactionInterceptor`;
    - resultado: a transação `REQUIRES_NEW` do ouvinte abre com o tenant já definido.
  - **Jobs agendados:** sem evento, usam `TenantContext.runAs` em volta de uma chamada a um serviço
    `@Transactional`, nunca dentro dele.
  - **Nota da implementação (sem mudança de comportamento):** a classe ficou
    `shared.tenant.TenantEventListenerAdvisor`, um `StaticMethodMatcherPointcutAdvisor` do Spring AOP com
    papel de infraestrutura, porque o AspectJ (`@Aspect`) não está no classpath. Ela também reconhece
    `@EventListener`, e a ordem `HIGHEST_PRECEDENCE` foi conferida na cadeia de advisors real
    (`TenantEventListenerTest`).
  - **Prova:** o teste de TEN-019 usa um `@ApplicationModuleListener` real e o usuário `smartroute_app` de
    verdade, no Testcontainers. No zonky, um superusuário ignoraria a RLS e o teste passaria mesmo com
    o bug.

## Segurança

- **`Roles`:** ganha `PLATFORM_ADMIN`.
- **`SecurityConfig`:** adiciona `.requestMatchers("/api/v1/carriers", "/api/v1/carriers/**").hasRole(PLATFORM_ADMIN)`.
  As regras atuais de viagens, auditoria e geocodificação ficam como estão. `PLATFORM_ADMIN` sozinho
  não tem `ADMIN` nem `DISPATCHER` e recebe 403 comum (TEN-021). O CORS não muda, porque os métodos são
  os mesmos.
- **Validação da transportadora (TEN-011, TEN-012):** o `TenantResolutionInterceptor`
  (`HandlerInterceptor` do `tenant`) vale para **`/api/**` exceto `/api/v1/carriers/**`**. Rotas novas de
  outros módulos (4.2+) ganham a checagem sem precisar entrar numa lista, e o `tenant` não conhece as URLs
  dos outros módulos.
  - **Ordem:** o interceptor roda depois da cadeia do Spring Security, então a autorização por perfil
    vem antes (spec).
  - **Validação:** lê a claim `tenant_id` do `JwtAuthenticationToken`, converte para UUID e consulta
    `TenantDirectory.isActive`.
  - **Falha:** qualquer problema lança `TenantUnavailableException`. O `GlobalExceptionHandler` a
    transforma em 403 com o `type` `urn:smartroute:problem:tenant-unavailable` e um texto único, sem
    dizer qual das quatro condições falhou.
  - **Limpeza:** o `TenantContext` e o MDC são limpos em `afterCompletion`.
  - **Testes que precisam de ajuste:** o interceptor afeta testes que já existem e que passam a precisar
    de `tenant_id` no JWT e de um `TenantDirectory` simulado no `@WebMvcTest`: `ApiSecurityTest`,
    `TripControllerTest`, `GeocodingControllerTest`, `ApiContractTest` e `TripApiIT`.
- **Escopo de plataforma (TEN-017, TEN-022):** um interceptor em `/api/v1/carriers/**` marca
  `TenantContext.platformScope()`, que define `app.platform_scope = on` e nenhum `app.tenant_id`.
- **Cache de status:** Caffeine `carrierStatus` com `expireAfterWrite=30s`.
  - Uma desativação feita em uma instância é sentida por todas em no máximo 30 s, abaixo dos 60 s de
    TEN-012.
  - Uma mudança de status também invalida a entrada local na hora.
- **CNPJ repetido (TEN-002):** o adapter confere `existsByCnpj` antes de gravar e usa `saveAndFlush`.
  - A constraint única é a rede de segurança: a `DataIntegrityViolationException` é capturada dentro do
    adapter e vira `DuplicateCnpjException` (409), sem passar pelo `handleUnexpected` (500 com a
    mensagem do banco).
  - O teste passa pelo commit real.
- **Guarda do papel de banco (`DatabaseRoleGuard`):** consulta só o catálogo, sem nomes de tabela, e
  impede a aplicação de subir se o usuário do datasource:
  - for superusuário, ou membro (direto ou herdado, via `pg_has_role(..., 'MEMBER')`) de algum papel com
    `rolsuper` ou `rolbypassrls`;
  - for dono, ou membro do papel dono, de qualquer tabela com `relrowsecurity`.

  A guarda vem ligada por padrão (`app.security.require-rls-role=true`) e só os testes com o banco
  embarcado a desligam. Sem ela, um deploy com o usuário errado desligaria a RLS em silêncio. Ela entra
  no mesmo commit que troca o usuário do compose, do `TripApiIT` e do `spring-boot:test-run`, para não
  quebrar o ambiente local.
- **Cobertura de RLS (`RlsCoverageTest`):** um teste de catálogo falha se:
  - alguma tabela com coluna `tenant_id` estiver sem `relrowsecurity` ou sem política;
  - o `smartroute_app` tiver `UPDATE`, `DELETE` ou `TRUNCATE` em `audit.*`.

  Isso protege as migrations das etapas 4.2+.
- **Keycloak (`infra/keycloak/smartroute-realm.json`):**
  - perfil de realm `PLATFORM_ADMIN`;
  - atributo `tenant_id` no User Profile, com edição só por `admin` e leitura por `admin` e `user`, e
    `unmanagedAttributePolicy` diferente de `ENABLED` (TEN-018);
  - mapper `oidc-usermodel-attribute-mapper` (`tenant_id` → claim, com `access.token.claim=true`) no
    `smartroute-frontend`;
  - `admin.dev` e `despacho.dev` com o `tenant_id` da transportadora inicial;
  - usuários novos `plataforma.dev` (só `PLATFORM_ADMIN`) e `semvinculo.dev` (`DISPATCHER` sem
    `tenant_id`), com a mesma senha de desenvolvimento por variável.

  O `--import-realm` não reimporta um realm que já existe: o `docs/seguranca.md` documenta
  `docker compose up -d --force-recreate keycloak`, que funciona porque o Keycloak de desenvolvimento usa
  um banco em memória.
- **Superfícies novas:**
  - o CNPJ entra pelo corpo e é validado pelo domínio;
  - o id da transportadora nunca vem do cliente nas rotas de negócio;
  - o texto do 403 é o mesmo para as quatro condições, para não revelar se uma transportadora existe.

## Observabilidade

- **MDC:** o interceptor coloca `tenantId` no MDC e remove no fim. O padrão de log
  (`logging.pattern.level`) passa a incluir `tenant=%X{tenantId:-}` (TEN-040).
- **O que nunca vai para log:** nome, CNPJ, coordenadas e endereços. O `TenantUnavailableException` não
  leva o valor da claim na mensagem.
- **Métricas:** sem métricas novas (Fase 7).

## Estratégia de testes

| Requisito | Nível do teste | Onde |
|---|---|---|
| TEN-001 | unitário + web | `CarrierTest`, `CnpjTest`, `CarrierControllerTest` (201, Location, CNPJ só dígitos) |
| TEN-002 | unitário + web + persistência | `CnpjTest` (DV), `CarrierControllerTest` (400 por campo), `CarrierPersistenceAdapterTest` (CNPJ repetido → 409) |
| TEN-003 | web + persistência | `CarrierControllerTest` (paginação, filtro, 404), `CarrierPersistenceAdapterTest` (ordem por nome) |
| TEN-004 | unitário + aplicação | `CarrierTest` (mesmo status → 409), `CarrierServiceTest` |
| TEN-005 | migração (embarcado) | `TenantMigrationTest`: popula até a V5, roda V6–V7, confere contagens, transportadora, conteúdo da auditoria inalterado e que UPDATE/DELETE na auditoria continuam recusados |
| TEN-010 | web + integração | `TenantResolutionInterceptorTest`; `TenantIsolationIT` (campo `tenantId` no corpo ignorado) |
| TEN-011 | web + segurança | `TenantResolutionInterceptorTest` (sem claim, não UUID, inexistente, inativa → mesmo corpo; rota fictícia de `/api/**` também checada). A ordem perfil → tenant é provada no `ApiSecurityTest`, com `SecurityConfig` e interceptor reais: DISPATCHER sem `tenant_id` em `/audit/**`, DRIVER sem `tenant_id` em `/trips` e PLATFORM_ADMIN sem `tenant_id` em `/trips` recebem 403 **sem** o `type` |
| TEN-012 | unitário | `CachedTenantDirectoryTest` com `Ticker` falso: inativa visível após 30 s e na hora após `changeStatus` local |
| TEN-013 | aplicação + integração | `TripServiceTest` (tenant da porta), `TenantIsolationIT` (lista e total só de A) |
| TEN-014 | web + integração | `TripControllerTest` (404 antes de 400/409), `TenantIsolationIT` (V2 sem alteração, sem auditoria, sem evento; histórico vazio) |
| TEN-015 | aplicação + persistência | `AuditServiceTest`, `AuditLogJdbcAdapterTest` |
| TEN-016 | aplicação + outbox | `TripServiceTest`, `TripEventOutboxTest` (evento serializado com `tenantId`) |
| TEN-017 | banco (embarcado, `SET ROLE smartroute_app`) | `RowLevelSecurityTest`: sem tenant → 0; com A → só A; INSERT de B recusado; UPDATE de linha de B afeta 0 linhas; mudar `tenant_id` da própria linha para B é recusado; escopo de plataforma grava auditoria CARRIER e lê 0. `RlsCoverageTest` (catálogo). `DatabaseRoleGuardTest` (superusuário, BYPASSRLS herdado, membro do dono) |
| TEN-018 | configuração | `KeycloakRealmTest` (lê o JSON do realm: atributo editável só por admin, mapper presente) |
| TEN-019 | integração (Testcontainers, usuário `smartroute_app`) | `TenantIsolationIT`: `@ApplicationModuleListener` de teste real recebe `TripCreated` e encontra a viagem pelo id (o aspecto definiu o tenant antes da transação); um ouvinte de evento sem tenant não encontra nada |
| TEN-020 | segurança | `ApiSecurityTest` (cada perfil em `/carriers/**`) |
| TEN-021 | segurança | `ApiSecurityTest` (`PLATFORM_ADMIN` com `tenant_id` em trips, audit, geocode → 403 sem o `type`) |
| TEN-022 | aplicação + banco | `CarrierServiceTest` (registro com antes/depois; recusa não grava), `RowLevelSecurityTest` (escopo de plataforma) |
| TEN-030 | Vitest + E2E | `TenantUnavailable.test.tsx`, `client.test.ts` (sem retry); E2E com `semvinculo.dev` |
| TEN-031 | Vitest | `SessionCacheGuard.test.tsx` (troca de `sub` limpa o cache antes de renderizar) |
| TEN-040 | web | `TenantResolutionInterceptorTest` (MDC preenchido e limpo) |
| TEN-041 | carga (`*PerfIT`) | `TripListPerformancePerfIT`: Testcontainers `postgres:15.10-alpine`, 1M linhas por `generate_series`, 10 tenants; a aplicação conecta como membro de `smartroute_app` (RLS ativa) e a medida é pela rota HTTP `GET /api/v1/trips` (com o `count` dos totais), 10 threads, p95 < 300 ms. Roda no perfil Maven `perf`, num workflow `perf.yml` com `workflow_dispatch` e agenda semanal, fora do CI de PR |

O CI de PR continua rodando o `./mvnw verify` (inclui `TenantIsolationIT`). O `TripApiIT` existente
passa a subir o Testcontainers com os dois usuários (dono e `smartroute_app`).

## Riscos e alternativas descartadas

| Risco ou alternativa | Decisão |
|---|---|
| Banco embarcado (zonky) roda como superusuário e ignora RLS | Os testes de RLS fazem `SET ROLE smartroute_app` na conexão. Tudo o que depende do fluxo da aplicação com RLS (TEN-013, TEN-014, TEN-019, TEN-041) roda no Testcontainers com um usuário de login de verdade. |
| `runAs` dentro de um método `@Transactional` chega tarde (a conexão já saiu do pool sem tenant) | Aspecto `TenantEventListenerAspect` fora da transação para ouvintes; para jobs, `runAs` em volta da chamada transacional. Testado com RLS real. |
| Tabelas novas (4.2+) esquecendo a RLS | Sem privilégios padrão (a aplicação não acessa tabela sem `GRANT` explícito) e `RlsCoverageTest` no catálogo. |
| Binários do banco embarcado em PG19 (o #86 foi mergeado), enquanto o compose e a produção usam PG15 | RLS e `set_config` se comportam igual nas duas versões. A prova de TEN-041 é feita no PG15 do Testcontainers. Recomendo voltar o BOM do zonky para 15.x em um PR à parte. |
| `SET LOCAL` por transação em vez de `set_config` por checkout | Descartado: exigiria um gancho em toda transação, e leituras fora de transação ficariam sem tenant. Definir no checkout cobre tudo e é sobrescrito a cada uso. |
| Hibernate `@TenantId` / filtro do Hibernate | Não cobre o `JdbcTemplate` da auditoria e não protege no banco. Fica só o filtro explícito na consulta mais a RLS. |
| Schema ou banco por tenant | Migrations N vezes, pool por tenant, e as etapas 4.2+ multiplicariam o custo. A coluna com RLS atende a constituição (art. 6.2) com uma só base. |
| Validar a transportadora num filtro do Spring Security | Rodaria antes da autorização e quebraria a ordem de TEN-011 (perfil antes da transportadora). Por isso fica no interceptor do MVC. |
| Cache de status por instância com 30 s | Atende TEN-012 sem Redis. Com Redis (rate limit multi-réplica), pode virar invalidação por evento. |
| `FORCE ROW LEVEL SECURITY` | Não usado: a aplicação já não é dona das tabelas, e o `FORCE` impediria backfills do Flyway. O `DatabaseRoleGuard` garante que a aplicação nunca use o dono. |
| 404 antes de 400 na mudança de status de viagem | A validação do corpo (Bean Validation) roda antes do método do controller. Um `@RestControllerAdvice(assignableTypes = TripController.class)` com `@Order(Ordered.HIGHEST_PRECEDENCE)` trata `MethodArgumentNotValidException` e `HttpMessageNotReadableException` só quando o handler é `updateTripStatus`: se a viagem não existe na transportadora, devolve o mesmo 404; senão (e no `createTrip`), o 400 de sempre. |

## ADRs

- **Nova:** [0010 — Isolamento multi-tenant por coluna `tenant_id` com Row-Level Security](../../docs/adr/0010-isolamento-multi-tenant-com-rls.md).
- **Inalteradas:** a 0004 já previa o módulo `tenant` e a RLS. A 0005 ganha só a claim nova, descrita na
  0010.

## Decisões pedidas ao mantenedor

1. **Cache de geocodificação por transportadora.** O plano assume a recomendação da spec: a chave inclui o
   tenant (T013). Se preferir compartilhar o cache, a T013 sai.
2. **TEN-041 fora do CI de PR.** O teste roda no workflow `perf.yml`, manual e semanal. Recomendação:
   assim, porque carregar 1M de linhas custa minutos a cada PR.
3. **Credenciais novas no `.env`.** Entram `APP_DB_USER`, `APP_DB_PASSWORD` e as do Flyway. Volumes de
   desenvolvimento existentes precisam de um comando único para criar o usuário (documentado).
