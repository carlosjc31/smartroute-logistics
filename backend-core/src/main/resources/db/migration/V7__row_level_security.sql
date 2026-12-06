-- Spec 005 (TEN-017), ADR 0010: o banco isola as transportadoras mesmo que uma consulta esqueça o filtro.
--
-- A aplicação se conecta com um usuário de login membro de smartroute_app (sem SUPERUSER, sem BYPASSRLS e sem
-- posse de tabelas); o Flyway roda com o dono das tabelas, que fica fora da RLS (sem FORCE) para poder fazer
-- backfills. No compose, o grupo e o usuário de login nascem em infra/postgres/init/10-app-user.sh; em produção,
-- o DBA cria o usuário de login e o põe no grupo (docs/seguranca.md). Aqui o grupo só é criado se faltar.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'smartroute_app') THEN
        CREATE ROLE smartroute_app NOLOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;
    END IF;
END
$$;

-- Schema neutro para a função das políticas: trip e audit não dependem do schema do módulo tenant (ADR 0004)
CREATE SCHEMA IF NOT EXISTS app_security;

-- Transportadora da sessão, gravada pela aplicação a cada conexão retirada do pool (TenantAwareDataSource).
-- Sem valor: NULL, e nenhuma linha passa pelas políticas (falha segura).
CREATE FUNCTION app_security.current_tenant() RETURNS uuid
    LANGUAGE sql STABLE
AS $$ SELECT NULLIF(current_setting('app.tenant_id', true), '')::uuid $$;

-- Permissões mínimas, tabela por tabela. Sem ALTER DEFAULT PRIVILEGES: cada migration futura faz o GRANT da
-- tabela que cria, junto com a política (RlsCoverageTest cobra).
GRANT USAGE ON SCHEMA trip, audit, tenant, events, app_security TO smartroute_app;
GRANT SELECT, INSERT, UPDATE ON trip.trips TO smartroute_app;
GRANT SELECT, INSERT ON audit.audit_log TO smartroute_app;           -- append-only também pelo GRANT (TRIP-012)
GRANT SELECT, INSERT, UPDATE ON tenant.carriers TO smartroute_app;   -- sem RLS: não há dado operacional
GRANT SELECT, INSERT, UPDATE, DELETE ON events.event_publication TO smartroute_app; -- outbox: só ids e status

ALTER TABLE trip.trips ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit.audit_log ENABLE ROW LEVEL SECURITY;

-- Viagens: só as da transportadora da sessão, para ler e para escrever. UPDATE de linha de outra transportadora
-- afeta zero linhas; mover uma viagem para outra transportadora é recusado pelo WITH CHECK.
CREATE POLICY trips_tenant_isolation ON trip.trips
    USING (tenant_id = app_security.current_tenant())
    WITH CHECK (tenant_id = app_security.current_tenant());

CREATE POLICY audit_tenant_read ON audit.audit_log
    FOR SELECT
    USING (tenant_id = app_security.current_tenant());

-- A única exceção (TEN-017, TEN-022): as operações da plataforma, sem transportadora, gravam a auditoria da
-- própria transportadora alterada, e continuam lendo zero linhas.
CREATE POLICY audit_tenant_insert ON audit.audit_log
    FOR INSERT
    WITH CHECK (
        tenant_id = app_security.current_tenant()
        OR (current_setting('app.platform_scope', true) = 'on'
            AND entity_type = 'CARRIER'
            AND entity_id = tenant_id)
    );
