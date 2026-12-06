---
id: "005"
title: Multi-tenant (transportadoras)
prefix: TEN
status: implemented
issues: [36]
module: tenant
depends_on: ["001", "004"]
---

# 005 — Multi-tenant (transportadoras)

## Contexto

Hoje o SmartRoute atende uma única transportadora. Qualquer `DISPATCHER` vê todas as viagens e qualquer
`ADMIN` lê toda a auditoria (specs [001](../001-trips/spec.md) e [004](../004-api-security/spec.md)). A
Fase 4 transforma o sistema em plataforma para várias transportadoras, e a constituição (artigo 6.2)
exige que os dados de uma nunca sejam visíveis a outra, com Row-Level Security no PostgreSQL. Esta spec
é a base das etapas seguintes (veículos, motoristas, clientes e pedidos: #37, #38, #39), que vão herdar
o isolamento.

Decisões do mantenedor (2026-12-03):

- a transportadora do usuário vem de um atributo `tenant_id` do usuário no Keycloak, levado ao token por
  um mapper, e cada usuário pertence a uma só transportadora;
- um perfil novo, `PLATFORM_ADMIN`, cadastra as transportadoras;
- os dados que já existem passam para uma transportadora inicial criada pela migration;
- um recurso de outra transportadora responde `404`, como se não existisse.

## Objetivos

- Cada transportadora vê e altera só as próprias viagens e a própria auditoria, pela API e no banco.
- A plataforma cadastra, desativa e reativa transportadoras sem acessar os dados operacionais delas.
- A migração não perde dado: tudo o que existe hoje continua acessível aos usuários atuais.

## Fora do escopo

- Tela de cadastro de transportadoras no painel: na 4.1 o `PLATFORM_ADMIN` usa a API (Swagger fora de
  produção). A tela entra em issue própria.
- Usuário em mais de uma transportadora, ou troca de transportadora ativa na sessão (Organizations do
  Keycloak). Isso exigiria uma spec nova.
- Criação de usuários no Keycloak pela API do SmartRoute. Na 4.1, o vínculo do usuário com a
  transportadora é feito no console de administração do Keycloak.
- Limites por transportadora (cota de viagens, rate limit por tenant) e cobrança.
- Veículos, motoristas, clientes e pedidos (#37, #38, #39), que já nascem com isolamento por esta spec.
- Documentos fiscais (#44). Por isso o CNPJ é opcional nesta etapa.

## Atores e perfis

| Perfil | O que pode fazer |
|---|---|
| `PLATFORM_ADMIN` (novo) | Cadastrar, listar, detalhar, desativar e reativar transportadoras. Não acessa viagens nem auditoria. |
| `ADMIN` | O que já fazia (spec 001), só na própria transportadora |
| `DISPATCHER` | O que já fazia (specs 001 e 002), só na própria transportadora |
| `DRIVER`, `CUSTOMER` | Nada ainda (#38, #39) |

## Requisitos

### Transportadoras

- **TEN-001** — Quando o `PLATFORM_ADMIN` envia o nome (1 a 120 caracteres, sem espaços nas pontas) e,
  opcionalmente, o CNPJ (14 dígitos, com ou sem máscara), o sistema deve criar a transportadora com
  status `ACTIVE`. A resposta é `201`, com o cabeçalho `Location` e o CNPJ guardado só com os dígitos.
- **TEN-002** — Se o nome for inválido ou o CNPJ não tiver 14 dígitos com os dígitos verificadores
  corretos, o sistema deve recusar com `400` e erros por campo. Se o CNPJ já pertencer a outra
  transportadora, deve recusar com `409`. Nomes repetidos são aceitos: o CNPJ é o único campo que
  identifica a transportadora.
- **TEN-003** — O sistema deve listar as transportadoras em ordem alfabética do nome, paginadas
  (página padrão 0, tamanho padrão 20, máximo 100), com filtro opcional por status, e detalhar uma
  transportadora pelo id. Um id desconhecido responde `404`.
- **TEN-004** — O `PLATFORM_ADMIN` deve poder mudar o status entre `ACTIVE` e `INACTIVE`. Desativar não
  apaga nem altera dado nenhum da transportadora. Mudar para o status atual deve responder `409`.
- **TEN-005** — A migração deve criar a transportadora `ACTIVE` "Transportadora inicial", sem CNPJ, e
  atribuir a ela todas as viagens e registros de auditoria existentes. Nenhum registro é apagado, e a
  contagem de viagens e de registros de auditoria é a mesma antes e depois. Os registros de auditoria só
  ganham a transportadora (o conteúdo não muda), e ao fim da migração a proteção de TRIP-012 continua
  ativa.

### Isolamento por transportadora

- **TEN-010** — A transportadora de uma requisição deve vir só da claim `tenant_id` (UUID) do token. O
  sistema deve ignorar qualquer transportadora informada no corpo, na query ou em cabeçalhos.
- **TEN-011** — Se o token não tiver `tenant_id`, se o valor não for um UUID, se a transportadora não
  existir ou se ela estiver `INACTIVE`, então as rotas de viagens, auditoria e geocodificação devem
  responder `403` em RFC 7807 com o `type` `urn:smartroute:problem:tenant-unavailable`, sem dizer qual
  das quatro condições ocorreu. A verificação de perfil vem antes: quem não tem o perfil da rota recebe o
  `403` comum (SEC-004), nunca o `tenant-unavailable`. As rotas de transportadoras não exigem
  `tenant_id`.
- **TEN-012** — Quando a transportadora é desativada, os usuários dela devem passar a receber o `403` de
  TEN-011 em no máximo 60 segundos, mesmo com o token ainda válido. Quando ela é reativada, voltam a ter
  acesso no mesmo prazo.
- **TEN-013** — Uma viagem criada deve pertencer à transportadora do usuário que a criou. A listagem, o
  detalhe, a mudança de status e o histórico de auditoria devem considerar só os dados da transportadora
  do usuário. Os totais da paginação também.
- **TEN-014** — Se o id de viagem pedido pertencer a outra transportadora, então o sistema deve
  responder exatamente como para um id inexistente: `404` com o mesmo corpo no detalhe e na mudança de
  status, e `200` com lista vazia no histórico de auditoria. O `404` vem antes da validação do corpo e da
  regra de transição (nunca `400` nem `409` para viagem de outra transportadora). A viagem não é
  alterada, e nenhum registro de auditoria nem evento é gerado.
- **TEN-015** — Todo registro de auditoria deve guardar a transportadora do dado alterado. O registro da
  criação ou da mudança de status de uma transportadora fica com a própria transportadora alterada.
- **TEN-016** — Os eventos `TripCreated` e `TripStatusChanged` devem levar o id da transportadora da
  viagem (altera TRIP-014; veja "Specs afetadas").
- **TEN-017** — O banco deve garantir o isolamento mesmo que uma consulta da aplicação esqueça o filtro.
  Na conexão da aplicação sem transportadora definida, as tabelas de viagens e de auditoria devem
  retornar zero linhas. Com uma transportadora definida, só as linhas dela devem aparecer, e o banco deve
  recusar `INSERT` ou `UPDATE` de linha de outra transportadora. A única exceção é a auditoria das
  operações do `PLATFORM_ADMIN` (TEN-022): o banco aceita gravar esse registro na transportadora
  alterada, e essa conexão continua lendo zero linhas de viagens e de auditoria. A tabela de
  transportadoras e o outbox de eventos (que só guarda ids, status e datas) não têm dado operacional e
  ficam fora do isolamento por linha; nenhuma rota de `ADMIN` ou `DISPATCHER` lê essas tabelas.
- **TEN-018** — O usuário não deve conseguir alterar o próprio `tenant_id` pelo console de conta do
  Keycloak. Só um administrador do Keycloak altera esse atributo.
- **TEN-019** — Trabalho fora de uma requisição (consumidor de evento, job agendado) deve rodar na
  transportadora do evento ou do dado que processa. Sem transportadora definida, ele não lê nem grava
  dado de viagem ou de auditoria (TEN-017).

### Segurança e acesso

- **TEN-020** — Somente `PLATFORM_ADMIN` deve acessar `/api/v1/carriers/**`; os demais perfis recebem
  `403`.
- **TEN-021** — Um `PLATFORM_ADMIN` sem `ADMIN` ou `DISPATCHER` não deve acessar viagens, auditoria nem
  geocodificação (`403`), mesmo que o token tenha `tenant_id`.
- **TEN-022** — A criação e cada mudança de status de uma transportadora devem gerar um registro de
  auditoria na mesma transação, com ator, data/hora, ação e estados antes/depois (nome, CNPJ e status).
  Uma mudança recusada não gera registro.

### Painel

- **TEN-030** — Quando a API responder o `403` de TEN-011, o painel deve mostrar "Seu usuário não está
  vinculado a uma transportadora ativa. Fale com o administrador." no lugar do conteúdo, com a opção de
  sair, e não deve tentar a requisição de novo sozinho.
- **TEN-031** — Ao sair, ou quando a sessão passa a ser de outro usuário no mesmo navegador, o painel deve
  descartar todos os dados do servidor guardados em cache antes de mostrar qualquer tela. O usuário novo
  nunca vê, nem por um instante, dados carregados na sessão anterior.

### Não funcionais

- **TEN-040** — Os logs de requisição autenticada devem incluir o id da transportadora (não o nome nem
  o CNPJ), para filtrar por tenant na observabilidade.
- **TEN-041** — A listagem paginada de viagens (TRIP-005) deve continuar respondendo em menos de 300 ms
  no p95 com 1 milhão de viagens divididas entre 10 transportadoras. A medida é feita com 10 requisições
  concorrentes, no PostgreSQL 15 do Testcontainers, em um runner `ubuntu-latest` padrão do GitHub
  Actions.

## Specs afetadas

O PR da implementação atualiza estas specs, para que descrevam o sistema como ele fica (fluxo em
`specs/README.md`):

- **001:** TRIP-005, TRIP-006, TRIP-007 e TRIP-013 passam a valer "na transportadora do usuário"
  (referência a TEN-013 e TEN-014). TRIP-010 ganha a transportadora no registro (TEN-015). TRIP-014 ganha
  o id da transportadora no evento (TEN-016). TRIP-020 e TRIP-021 ganham a exigência de transportadora
  ativa (TEN-011). "Separação por transportadora" sai do "Fora do escopo".
- **002:** GEO-010 ganha a exigência de transportadora ativa (TEN-011).
- **004:** o isolamento por tenant sai do "Fora do escopo", com referência a esta spec.

## Critérios de aceite

```gherkin
Cenário: cadastrar transportadora (TEN-001)
  Dado um usuário com o perfil PLATFORM_ADMIN
  Quando ele envia POST /api/v1/carriers com nome "Rápido Sul Ltda" e CNPJ "11.222.333/0001-81"
  Então a resposta é 201 com Location /api/v1/carriers/{id}
  E a transportadora tem status ACTIVE e CNPJ "11222333000181"

Cenário: CNPJ inválido ou repetido (TEN-002)
  Dado que já existe a transportadora com CNPJ "11222333000181"
  Quando o PLATFORM_ADMIN cadastra outra com CNPJ "11222333000181"
  Então a resposta é 409
  E com CNPJ "11222333000182" (dígito verificador errado) a resposta é 400 com erro no campo cnpj

Cenário: migração preserva os dados (TEN-005)
  Dado um banco com 42 viagens e 97 registros de auditoria antes da migration
  Quando a migration roda
  Então existem 42 viagens e 97 registros, todos da "Transportadora inicial"

Cenário: viagem de outra transportadora (TEN-013, TEN-014)
  Dado a viagem V1 da transportadora A e a viagem V2 da transportadora B
  E o despachante "despacho.a" da transportadora A
  Quando ele lista as viagens
  Então vê V1 e não vê V2, e o total é 1
  E GET /api/v1/trips/{V2} responde 404 com o mesmo corpo de um id inexistente
  E PATCH /api/v1/trips/{V2}/status com IN_TRANSIT responde 404, e V2 continua PENDING

Cenário: transportadora vinda do corpo é ignorada (TEN-010)
  Dado o despachante da transportadora A
  Quando ele cria uma viagem com o campo extra "tenantId" da transportadora B no corpo
  Então a viagem criada pertence à transportadora A

Cenário: usuário sem transportadora (TEN-011, TEN-030)
  Dado um DISPATCHER cujo token não tem a claim tenant_id
  Quando o painel chama GET /api/v1/trips
  Então a resposta é 403 com type "urn:smartroute:problem:tenant-unavailable"
  E o painel mostra "Seu usuário não está vinculado a uma transportadora ativa. Fale com o administrador."

Cenário: transportadora desativada (TEN-004, TEN-012)
  Dado o despachante da transportadora A, com token válido por mais 5 minutos
  Quando o PLATFORM_ADMIN muda A para INACTIVE
  Então em no máximo 60 segundos o despachante recebe 403 em GET /api/v1/trips
  E as viagens de A continuam no banco, sem alteração

Cenário: banco isola sem filtro na consulta (TEN-017)
  Dado viagens das transportadoras A e B
  Quando a conexão da aplicação define a transportadora A e executa "SELECT count(*) FROM trip.trips"
  Então o resultado conta só as viagens de A
  E sem transportadora definida o resultado é 0
  E um INSERT de viagem com a transportadora B é recusado pelo banco

Cenário: administrador da plataforma não vê viagens (TEN-020, TEN-021)
  Dado um usuário só com PLATFORM_ADMIN e tenant_id da transportadora A
  Quando ele chama GET /api/v1/trips
  Então a resposta é 403 sem o type "urn:smartroute:problem:tenant-unavailable"
  E um DISPATCHER que chama GET /api/v1/carriers recebe 403

Cenário: viagem de outra transportadora com corpo inválido (TEN-014)
  Dado a viagem V2 da transportadora B, em COMPLETED
  Quando o despachante da transportadora A envia PATCH /api/v1/trips/{V2}/status com IN_TRANSIT
  Então a resposta é 404, e não 409
  E GET /api/v1/audit/trips/{V2} feito pelo ADMIN de A responde 200 com lista vazia

Cenário: consumidor de evento na transportadora certa (TEN-016, TEN-019)
  Dado que o despachante da transportadora A cria a viagem V1
  Quando um consumidor do evento TripCreated lê a viagem pelo id do evento
  Então ele encontra V1, porque roda na transportadora A informada no evento

Cenário: troca de usuário no mesmo navegador (TEN-031)
  Dado que o despachante da transportadora A listou as viagens e saiu
  Quando o despachante da transportadora B entra no mesmo navegador
  Então a lista mostra só viagens de B desde a primeira renderização

Cenário: auditoria da transportadora (TEN-015, TEN-022)
  Dado a transportadora A ativa
  Quando o PLATFORM_ADMIN "plataforma.dev" muda A para INACTIVE
  Então existe um registro de auditoria da transportadora A, com ator "plataforma.dev", status antes
  ACTIVE e depois INACTIVE
```

## Dados pessoais (LGPD)

| Dado | Titular | Base legal | Retenção | Quem acessa |
|---|---|---|---|---|
| Vínculo usuário ↔ transportadora (`tenant_id`) | Funcionário | Execução de contrato | Enquanto houver vínculo (como o usuário no Keycloak) | Keycloak; o backend só lê do token |
| Nome e CNPJ da transportadora | Pessoa jurídica. Um MEI pode identificar a pessoa física, então o dado é tratado como pessoal | Execução de contrato | A definir antes de produção (questão em aberto) | `PLATFORM_ADMIN`; o nome também aparece na auditoria da transportadora |
| Ator da auditoria das transportadoras | Funcionário da plataforma | Legítimo interesse (prestação de contas) | Como a auditoria de viagens (#34) | Ninguém pela API na 4.1 (fica só no banco) |

A spec não cria dado de localização novo. O cache de geocodificação (GEO-003) é indexado pelo texto
buscado, que pode ser um endereço de pessoa (constituição, artigo 5.2), e por isso a forma de
compartilhá-lo é uma questão em aberto. O [`docs/lgpd.md`](../../docs/lgpd.md) será atualizado no PR da implementação.

## Questões em aberto

- [ ] **Retenção dos dados de uma transportadora desativada** (mantenedor). Recomendação: manter por
      5 anos depois da desativação, pela guarda fiscal, e depois anonimizar com o job da #34. Precisa
      estar definido antes de produção (constituição, artigo 5.3). Não bloqueia a aprovação nem a
      implementação, mas a 005 não vai a produção sem esse prazo.
- [ ] **Cache de geocodificação compartilhado** (mantenedor). Um acerto de cache responde mais rápido, e
      isso revela pelo tempo que outra transportadora buscou o mesmo texto. Recomendação: separar o cache
      por transportadora. O custo é repetir a busca no Nominatim (1 req/s) quando duas transportadoras
      procuram o mesmo lugar, o que é raro.
- [ ] **Leitura da auditoria das transportadoras** (mantenedor). Na 4.1 ela é gravada (TEN-022), mas
      não há rota de leitura. Recomendação: abrir uma issue para `GET /api/v1/audit/carriers/{id}`, só
      para `PLATFORM_ADMIN`.
- [ ] **TEN-041 no CI** (plano): definir se o teste de carga roda em todo PR ou só sob demanda.
- [ ] **Nome do módulo** (plano): o módulo do backend se chama `tenant`, como na ADR 0004. A entidade e a
      rota usam "carrier" (`/api/v1/carriers`), o termo de negócio.
