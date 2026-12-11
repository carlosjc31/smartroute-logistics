# Tasks — 005 Multi-tenant (transportadoras)

Spec: [`spec.md`](spec.md) · Plano: [`plan.md`](plan.md) · ADR: [0010](../../docs/adr/0010-isolamento-multi-tenant-com-rls.md)

Regras:
- Cada task é pequena (cabe em um commit), tem um resultado verificável e cita os requisitos que cobre.
- Ordem: contrato → domínio → aplicação → persistência → adapters/API → frontend → docs.
- Teste primeiro sempre que possível: a task só termina com o teste passando.
- `[P]` marca tasks que podem rodar em paralelo com a anterior (não tocam os mesmos arquivos).
- **Cada commit deixa `./mvnw verify`, `npm test` e o compose funcionando.** Por isso algumas tasks são
  fatias verticais: uma mudança que quebraria testes existentes entra junto com o ajuste deles.
- **Contrato:** o `ApiContractTest` exige que as rotas publicadas sejam exatamente as do contrato. As
  rotas de `/api/v1/carriers` entram no contrato na T012, no mesmo commit do controller. Dentro da task,
  o contrato é escrito primeiro. O desenho do contrato já está no plano.

## Base (shared e domínio)

- [x] T001 — Em `contracts/api/openapi.yaml`, documentar o `type` `urn:smartroute:problem:tenant-unavailable`
      na resposta `Forbidden` (descrição e exemplo, sem mudar o esquema) e regenerar `schema.d.ts`. O
      `oasdiff` e o `ApiContractTest` passam. (TEN-011)
- [x] T002 — Em `shared`:
      - `TenantContext` (por thread, com `runAs` e `platformScope`), `CurrentTenantPort` e o adapter dela;
      - interface `TenantScopedEvent`;
      - `TenantUnavailableException`, que vira 403 com o `type` e um texto único;
      - `InvalidFieldException`, que vira 400 com `errors[field]`.

      Testes unitários do contexto e do `GlobalExceptionHandler`. Nenhum comportamento atual muda.
      (TEN-010, TEN-011, TEN-002)
- [x] T003 [P] — `tenant.domain`:
      - `Cnpj`: máscara, dígitos verificadores, recusa de sequência repetida e `InvalidFieldException("cnpj")`;
      - `CarrierStatus`;
      - `Carrier`: nome de 1 a 120 caracteres sem espaços nas pontas; `changeStatus` com o mesmo status é
        recusado (409).

      Testes `CnpjTest` e `CarrierTest`. (TEN-001, TEN-002, TEN-004)

## Cadastro de transportadoras (persistência e status)

- [x] T004 — `V5__tenant_carriers.sql` (schema `tenant`, tabela, índice, transportadora inicial com id
      fixo), mais `CarrierEntity`, `CarrierJpaRepository` e `CarrierPersistenceAdapter`.
      - Listagem por nome, com filtro por status.
      - CNPJ repetido: `existsByCnpj` mais `saveAndFlush`, e a `DataIntegrityViolationException` capturada
        no adapter vira `DuplicateCnpjException` (409).
      - Nada de CNPJ em log: `logServerErrorDetail=false` na URL JDBC e o `SqlExceptionHelper` em `OFF`.

      `CarrierPersistenceAdapterTest` passa pelo commit real. (TEN-002, TEN-003, TEN-005)
- [x] T005 — `TenantDirectory` (API pública do `tenant`) com o cache Caffeine `carrierStatus` (30 s) e um
      método de invalidação. `CachedTenantDirectoryTest` usa um `Ticker` falso. (TEN-011, TEN-012)

## Isolamento na aplicação (fatia vertical)

- [x] T006 — Coluna `tenant_id` de ponta a ponta. É a maior task: separá-la quebraria o build no meio.
      - `V6__tenant_id_on_trips_and_audit.sql`: `ADD COLUMN ... NOT NULL DEFAULT <inicial>` e depois
        `DROP DEFAULT`; índices novos; remoção de `idx_trips_created_at` e `idx_trips_status_created_at`.
      - `Trip.tenantId`; `TripCreated` e `TripStatusChanged` com `tenantId`, implementando
        `TenantScopedEvent`.
      - `TripEntity` e `TripPersistenceAdapter` filtrando por tenant (`findByIdAndTenantId` e a listagem
        com os totais).
      - `AuditEntry.tenantId`; `AuditLogJdbcAdapter` grava e filtra; `AuditService.record` usa o tenant
        atual.
      - `TripService` lê o tenant de `CurrentTenantPort`.
      - `TenantResolutionInterceptor` em `/api/**`, exceto `/api/v1/carriers/**`, com o MDC `tenantId` e
        o padrão de log.
      - Ajustar os testes existentes que passam a exigir `tenant_id` no JWT ou um `TenantDirectory`
        simulado: `ApiSecurityTest`, `TripControllerTest`, `GeocodingControllerTest`, `ApiContractTest`,
        `TripApiIT`, `TripServiceTest`, `TripPersistenceAdapterTest`, `AuditServiceTest`,
        `AuditLogJdbcAdapterTest` e `TripEventOutboxTest`.

      Testes novos:
      - `TenantMigrationTest`: contagens iguais, tudo na transportadora inicial, conteúdo da auditoria
        inalterado e trigger ativa;
      - `TenantResolutionInterceptorTest`: as quatro condições dão o mesmo 403, uma rota qualquer de
        `/api/**` também é checada, e o MDC é preenchido e limpo;
      - no `ApiSecurityTest`, a ordem perfil → tenant: DISPATCHER sem `tenant_id` em `/audit/**`, DRIVER
        sem `tenant_id` em `/trips` e PLATFORM_ADMIN sem `tenant_id` em `/trips` recebem 403 sem o `type`.

      (TEN-005, TEN-010, TEN-011, TEN-013, TEN-014, TEN-015, TEN-016, TEN-040)

## Isolamento no banco

- [x] T007 — `V7__row_level_security.sql`:
      - papel `smartroute_app`, criado se não existir, com permissões por tabela e sem privilégios padrão;
      - schema `app_security` com `current_tenant()`;
      - políticas de viagens e auditoria, e a exceção de plataforma;
      - `TenantAwareDataSource`.

      Testes:
      - `RowLevelSecurityTest` (`SET ROLE smartroute_app`): sem tenant → 0; com A → só A; INSERT de B
        recusado; UPDATE de linha de B afeta 0 linhas; trocar o próprio `tenant_id` para B é recusado;
        o escopo de plataforma grava auditoria `CARRIER` e lê 0;
      - `RlsCoverageTest` (catálogo);
      - duas conexões seguidas do pool não herdam valor.

      A aplicação local ainda usa o dono, então nada quebra. (TEN-017, TEN-022)
- [x] T008 — Usuários de banco, num único commit para não quebrar o ambiente:
      - `infra/postgres/init/10-app-user.sh`, que cria o grupo `smartroute_app`, o usuário de login e o
        `GRANT`;
      - `APP_DB_USER`, `APP_DB_PASSWORD`, `SPRING_FLYWAY_USER` e `SPRING_FLYWAY_PASSWORD` no compose e
        nos perfis, sem padrão, com placeholders no `.env.example`;
      - `DatabaseRoleGuard`, ligado por padrão;
      - `TripApiIT` e `spring-boot:test-run` com os dois usuários.

      `DatabaseRoleGuardTest` cobre: superusuário, `BYPASSRLS` alcançado por papel e membro do dono são
      recusados; um usuário membro de `smartroute_app` é aceito. O `docker compose up` em volume novo
      precisa funcionar. (TEN-017)
- [x] T009 — `TenantEventListenerAspect`, mais o `TenantIsolationIT` (Testcontainers PG15, com o usuário
      da T008) cobrindo:
      - os cenários de TEN-010, TEN-013 e TEN-014 dos critérios de aceite;
      - um `@ApplicationModuleListener` de teste real que recebe `TripCreated` e encontra a viagem pelo
        id;
      - um ouvinte sem tenant, que não encontra nada.

      (TEN-010, TEN-013, TEN-014, TEN-016, TEN-019)
- [x] T010 [P] — 404 antes de 400/409 na mudança de status de viagem de outra transportadora:
      `@RestControllerAdvice` restrito ao `TripController`, com `@Order(HIGHEST_PRECEDENCE)` e só para o
      `updateTripStatus`. O `TripControllerTest` cobre também o `createTrip`, que continua com o 400 de
      sempre. (TEN-014)

## Cadastro de transportadoras (aplicação e API)

- [x] T011 — `AuditService.recordCarrierChange`, `AuditService.CARRIER` e as ações `CARRIER_CREATED` e
      `CARRIER_STATUS_CHANGED`. `CarrierService` (criar, listar, detalhar, mudar status), com auditoria na
      mesma transação e invalidação do `TenantDirectory`. `CarrierServiceTest` verifica que uma recusa não
      grava auditoria. (TEN-001, TEN-003, TEN-004, TEN-015, TEN-022)
- [x] T012 — Contrato das rotas `/api/v1/carriers`, `/{id}` e `/{id}/status`, com os esquemas do plano e
      o `schema.d.ts` regenerado. No mesmo commit:
      - `CarrierController` e `CarrierApiMapper`;
      - interceptor de escopo de plataforma;
      - `Roles.PLATFORM_ADMIN` e a regra do `SecurityConfig`.

      Testes:
      - `CarrierControllerTest`: 201 com Location e CNPJ só com dígitos; 400 por campo para nome e CNPJ
        (dígito verificador); 404; 409; paginação;
      - `ApiSecurityTest`: os quatro perfis em carriers, e `PLATFORM_ADMIN` com `tenant_id` em trips,
        audit e geocode recebendo 403 sem o `type`;
      - `ApiContractTest`.

      (TEN-001, TEN-002, TEN-003, TEN-004, TEN-020, TEN-021, TEN-022)
- [x] T013 [P] — Chave do cache de geocodificação com a transportadora. Ajustar o `GeocodingCacheTest`.
      (decisão da questão em aberto da spec; sem ID novo)

## Keycloak

- [x] T014 — Realm do Keycloak:
      - perfil `PLATFORM_ADMIN`;
      - atributo `tenant_id` editável só por admin, com `unmanagedAttributePolicy` diferente de `ENABLED`;
      - mapper com `access.token.claim=true`;
      - `tenant_id` em `admin.dev` e `despacho.dev`;
      - usuários `plataforma.dev` e `semvinculo.dev`.

      O `KeycloakRealmTest` lê o JSON. (TEN-018, TEN-010)

## Frontend

- [x] T015 — Erro `tenant-unavailable` no painel:
      - `ApiError` reconhece o `type`;
      - o QueryClient não tenta de novo;
      - o componente `TenantUnavailable` (mensagem da spec e botão Sair) aparece no `Layout`.

      Testes `client.test.ts` e `TenantUnavailable.test.tsx`. No E2E, `semvinculo.dev` vê a mensagem
      (depende da T014). (TEN-030)
- [x] T016 [P] — `SessionCacheGuard` em `shared/auth`: chama `queryClient.clear()` ao sair e quando o `sub`
      muda, antes de renderizar. `SessionCacheGuard.test.tsx`. (TEN-031)

## Carga

- [x] T017 [P] — `TripListPerformancePerfIT` (perfil Maven `perf`):
      - Testcontainers `postgres:15.10-alpine`, com a aplicação conectada como membro de `smartroute_app`;
      - 1M viagens em 10 tenants, geradas por `generate_series`;
      - `GET /api/v1/trips` por HTTP, com 10 threads e p95 < 300 ms.

      Inclui o workflow `.github/workflows/perf.yml` (`workflow_dispatch` e agenda semanal). (TEN-041)

## Fechamento

- [x] T018 — Atualizar a documentação:
      - specs 001, 002 e 004, conforme a seção "Specs afetadas" da spec 005;
      - `docs/lgpd.md`, com a tabela da spec 005;
      - `docs/seguranca.md`: usuários de banco e quem cria cada um em produção, RLS, comando para volumes
        antigos, `--force-recreate keycloak` e `PLATFORM_ADMIN`;
      - `CLAUDE.md`: módulo `tenant`, variáveis novas, `TenantScopedEvent` e `runAs` fora da transação;
      - a ADR 0010 para `Aceita`.
- [x] T019 — `python3 scripts/check_spec_traceability.py` sem falhas, com todos os `@req TEN-*`
      presentes, e spec 005 em `status: implemented` no cabeçalho e no índice.

## Cobertura dos requisitos

| Requisito | Tasks |
|---|---|
| TEN-001 | T003, T011, T012 |
| TEN-002 | T002, T003, T004, T012 |
| TEN-003 | T004, T011, T012 |
| TEN-004 | T003, T011, T012 |
| TEN-005 | T004, T006 |
| TEN-010 | T002, T006, T009, T014 |
| TEN-011 | T001, T002, T005, T006 |
| TEN-012 | T005 |
| TEN-013 | T006, T009 |
| TEN-014 | T006, T009, T010 |
| TEN-015 | T006, T011 |
| TEN-016 | T006, T009 |
| TEN-017 | T007, T008 |
| TEN-018 | T014 |
| TEN-019 | T009 |
| TEN-020 | T012 |
| TEN-021 | T012 |
| TEN-022 | T007, T011, T012 |
| TEN-030 | T015 |
| TEN-031 | T016 |
| TEN-040 | T006 |
| TEN-041 | T017 |
