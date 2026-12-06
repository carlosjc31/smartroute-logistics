-- Spec 005 (multi-tenant): cadastro de transportadoras no schema do módulo tenant (ADR 0004, ADR 0010).
-- Sem Row-Level Security: não há dado operacional aqui, e só o módulo tenant lê esta tabela.
CREATE SCHEMA IF NOT EXISTS tenant;

CREATE TABLE tenant.carriers (
    id         UUID PRIMARY KEY,
    name       VARCHAR(120) NOT NULL,
    -- CNPJ só com dígitos (opcional nesta etapa); pode identificar um MEI, então é tratado como dado pessoal
    cnpj       CHAR(14) UNIQUE,
    status     VARCHAR(10)  NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_carriers_name ON tenant.carriers (name, id);

-- TEN-005: os dados que já existem passam para esta transportadora (V6). Id fixo para os usuários de
-- desenvolvimento do realm do Keycloak apontarem para ela.
INSERT INTO tenant.carriers (id, name, cnpj, status, created_at, updated_at)
VALUES ('00000000-0000-4000-8000-000000000001', 'Transportadora inicial', NULL, 'ACTIVE', now(), now());
