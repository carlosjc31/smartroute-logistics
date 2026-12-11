#!/bin/sh
# Usuário de banco da aplicação (spec 005, ADR 0010): login membro do grupo smartroute_app, sem SUPERUSER,
# sem BYPASSRLS e sem posse de tabelas, para que a Row-Level Security valha para o backend. O Flyway continua
# com o POSTGRES_USER (dono das tabelas). As permissões nas tabelas vêm das migrations (V7 em diante).
#
# Roda sozinho na criação do volume (docker-entrypoint-initdb.d). É idempotente: para um volume antigo, rode
#   docker compose exec db sh /docker-entrypoint-initdb.d/10-app-user.sh
set -eu
: "${APP_DB_USER:?Defina APP_DB_USER no .env}"
: "${APP_DB_PASSWORD:?Defina APP_DB_PASSWORD no .env}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  --set=app_user="$APP_DB_USER" --set=app_password="$APP_DB_PASSWORD" <<'SQL'
SELECT 'CREATE ROLE smartroute_app NOLOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE'
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'smartroute_app')
\gexec
SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE IN ROLE smartroute_app',
              :'app_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'app_user')
\gexec
SELECT format('ALTER ROLE %I PASSWORD %L', :'app_user', :'app_password')
\gexec
SQL
