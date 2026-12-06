-- Testcontainers (*IT): mesmo arranjo do compose (infra/postgres/init/10-app-user.sh). A API conecta com um
-- usuário membro de smartroute_app, sem BYPASSRLS; o Flyway, com o dono. Senha sintética de um banco descartável.
CREATE ROLE smartroute_app NOLOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;
CREATE ROLE smartroute_it LOGIN PASSWORD 'it-only-not-a-secret' IN ROLE smartroute_app;
