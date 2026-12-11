-- Spec 005 (TEN-005): viagens e auditoria passam a pertencer a uma transportadora. Os dados que já existem ficam
-- com a "Transportadora inicial" (V5). ADD COLUMN com DEFAULT constante só altera metadados no PostgreSQL 11+:
-- nenhuma linha é reescrita, não há UPDATE e a trigger de imutabilidade da auditoria (TRIP-012) nunca é desligada.
-- Sem FK para tenant.carriers: um módulo não depende das tabelas de outro (ADR 0004).
ALTER TABLE trip.trips ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-4000-8000-000000000001';
ALTER TABLE trip.trips ALTER COLUMN tenant_id DROP DEFAULT;

ALTER TABLE audit.audit_log ADD COLUMN tenant_id UUID NOT NULL DEFAULT '00000000-0000-4000-8000-000000000001';
ALTER TABLE audit.audit_log ALTER COLUMN tenant_id DROP DEFAULT;

-- Listagem de viagens por transportadora (TRIP-005, TEN-013, TEN-041). Os índices antigos, sem tenant_id na
-- frente, deixam de ser usados e só encareceriam as escritas.
CREATE INDEX idx_trips_tenant_created_at ON trip.trips (tenant_id, created_at DESC);
CREATE INDEX idx_trips_tenant_status_created_at ON trip.trips (tenant_id, status, created_at DESC);
DROP INDEX IF EXISTS trip.idx_trips_created_at;
DROP INDEX IF EXISTS trip.idx_trips_status_created_at;
-- A auditoria mantém idx_audit_log_entity (entity_type, entity_id, occurred_at): já é seletivo por entity_id.
