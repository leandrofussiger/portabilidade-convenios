# Plataforma de Portabilidade de Convênios de Desconto em Folha

Solução fullstack (**Java 21 + Spring Boot 3** e **React + TypeScript**) que simula o fluxo completo de portabilidade de convênios de desconto em folha, incluindo integração assinada (HMAC-SHA256), idempotência ponta a ponta, acompanhamento assíncrono via **Redis Streams + Delayed Retry (ZSET) + DLQ**, atualização da conta de recebimento, trilha de auditoria imutável (*append-only*) e um microserviço independente simulando a **Central de Convênios**.

---

## Arquitetura da Solução

![System Design — Plataforma de Portabilidade de Convênios](docs/diagrams/system-design.png)

> Versões vetorial e alta resolução disponíveis em [`docs/diagrams/system-design.svg`](docs/diagrams/system-design.svg) e [`docs/diagrams/system-design.png`](docs/diagrams/system-design.png).

```text
┌─────────────────────────┐      HTTP /api/*       ┌──────────────────────────────────────┐
│  Frontend (React + TS)  │ ─────────────────────▶ │   Backend Plataforma (Spring Boot)   │
│  Vite + Tailwind + RQ   │       :5173            │               :8080                  │
└─────────────────────────┘                        ├──────────────────┬───────────────────┤
                                                   │ PostgreSQL 16/17 │ Redis 7 / Upstash │
                                                   │ (Source of Truth │ • Lock Idempot.   │
                                                   │  UNIQUE idemp,   │ • Streams (Group) │
                                                   │  Audit Append)   │ • ZSET Delayed    │
                                                   │                  │ • Cache-Aside     │
                                                   └──────────────────┴─────────┬─────────┘
                                                                                │ HTTP + HMAC-SHA256
                                                                                │ + Idempotency-Key
                                                                                ▼
                                                   ┌──────────────────────────────────────┐
                                                   │  Central de Convênios Mock (Java)    │
                                                   │               :8081                  │
                                                   │ • Opt-in & Agenda Futura             │
                                                   │ • 202 + Protocolo / 204 Retry-After  │
                                                   │ • Simulador de Falhas (Chaos Mode)   │
                                                   └──────────────────────────────────────┘
```

### Estrutura do Repositório

```text
.
├── AGENTS.md                 # Regras, invariantes e guardrails do harness do agente de IA
├── docs/
│   ├── specs/                # Especificação funcional, máquina de estados e contratos de API
│   ├── adr/                  # Architecture Decision Records (ADR-001 a ADR-004)
│   ├── diagrams/             # Diagrama de System Design por operação (.png e .svg)
│   ├── sql/                  # Script consolidado PostgreSQL/Supabase (constraints, trigger e RLS)
│   └── ai-harness/           # Log completo do uso de IA (prompts, restrições e resultados)
├── central-mock/             # Microserviço Spring Boot simulando a Central de Convênios (:8081)
├── backend/                  # Plataforma da Nova Credora em Spring Boot 3 (:8080)
├── frontend/                 # Aplicação SPA em React + TypeScript (:5173)
└── docker-compose.yml        # Orquestração completa (Postgres, Redis, Central, Backend, Frontend)
```

---

## Instruções de Execução

### Opção 1 — Tudo via Docker Compose (Recomendado)

Pré-requisito: Docker + Docker Compose.

```bash
docker compose up --build
```

Serviços expostos:
- **Frontend:** http://localhost:5173
- **Backend API:** http://localhost:8080 (Swagger UI: http://localhost:8080/swagger-ui.html)
- **Central de Convênios (Mock):** http://localhost:8081 (Swagger UI: http://localhost:8081/swagger-ui.html)
- **PostgreSQL:** `localhost:5432` (`portabilidade` / `portabilidade`)
- **Redis:** `localhost:6379`

Para derrubar e limpar volumes:
```bash
docker compose down -v
```

### Opção 2 — Execução Local (Desenvolvimento / Sem Docker)

Pré-requisitos: **Java 21**, **Maven 3.9+** e **Node.js 20+**.

1. **Subir a Central de Convênios Mock (`:8081`)**:
   ```bash
   cd central-mock
   mvn spring-boot:run
   ```

2. **Subir o Backend (`:8080`)**:
   - Com PostgreSQL + Redis rodando localmente:
     ```bash
     cd backend
     mvn spring-boot:run
     ```
   - **Ou sem precisar de Postgres/Redis (profile `local` com H2 em modo PostgreSQL + fila em memória):**
     ```bash
     cd backend
     mvn spring-boot:run -Dspring-boot.run.profiles=local
     ```
   - **Ou conectado ao PostgreSQL gerenciado no Supabase (profile `supabase`):**
     Copie `.env.example`, preencha `SUPABASE_DB_URL`, `SUPABASE_DB_USERNAME` e `SUPABASE_DB_PASSWORD` (obtidos em *Connect → Session Pooler* no painel do Supabase) e execute:
     ```bash
     cd backend
     mvn spring-boot:run -Dspring-boot.run.profiles=supabase
     ```
     *(Os scripts PostgreSQL + trigger `append-only` + RLS também estão versionados em `backend/src/main/resources/db/postgres/V3__postgres_audit_trigger_and_rls.sql` e `docs/sql/supabase-full-schema.sql`.)*

3. **Subir o Frontend (`:5173`)**:
   ```bash
   cd frontend
   npm install
   npm run dev
   ```

### Executando os Testes Automatizados

```bash
# Testes do simulador da Central (3 testes: HMAC, idempotência, 204 Retry-After -> CONFIRMADA, novo beneficiário)
cd central-mock
mvn test

# Testes da Plataforma (19 testes: máquina de estados, HMAC, Circuit Breaker + 422, Redis Streams, Redis Cache-Aside, WireMock E2E)
cd ../backend
mvn test

# Verificação de tipos TypeScript + build do frontend
cd ../frontend
npm run build
```

---

## Como Demonstrar os Cenários (Guia de Apresentação)

1. **Cadastro de Novo Beneficiário / Convênio (Simulador + Evicção de Cache):** acesse http://localhost:5173 e clique em **Novo Beneficiário** no Passo 1. Preencha nome, clique em **Gerar** para criar um CPF válido, escolha o convênio/órgão pagador, banco de origem, quantidade e valor das parcelas futuras.
   - O simulador cria o beneficiário (`BEN-005+`) com agenda de parcelas `ABERTA` e o backend executa **`[CACHE EVICT]`** em `portabilidade:cache:beneficiarios` para atualizar o catálogo imediatamente.
2. **Opt-in e Agenda de Descontos Futuros:** clique em **Registrar Opt-in** para `BEN-001` (Maria Fernanda Silva) ou para o beneficiário recém-criado. A agenda é consultada em tempo real na Central exibindo parcelas elegíveis (`ABERTA`) e inelegíveis (`LIQUIDADA` / `PORTADA`).
3. **Portabilidade Assíncrona + Atualização de Conta + Correlation ID (UUID):** selecione uma ou mais parcelas `ABERTA`, informe a conta de recebimento destino e clique em **Registrar Operação**.
   - O Passo 3 exibe o card fixo **`HTTP 202 Accepted · X-Idempotent-Replay: false`** com o `protocolo` retornado pela Central.
   - O worker em **Redis Streams** realiza polling respeitando `204 No Content` + `Retry-After` até receber `CONFIRMADA`, atualizando a conta de recebimento na plataforma e na agenda da Central — tudo rastreado nos consoles com o **mesmo `[corr=<UUID>]`** (`X-Correlation-Id` propagado via HTTP e dentro do payload do Redis Stream).
4. **Teste de Idempotência ao Vivo:** logo após registrar, clique em **Testar Idempotência (Reenviar mesma chave)** — o backend identifica a `Idempotency-Key` repetida, não chama a Central novamente e o card muda para **`HTTP 200 OK · X-Idempotent-Replay: true`** com contador de reenvios bloqueados (`1x bloqueado`), sem gerar duplicidade.
5. **Trilha de Auditoria Imutável + Cache-Aside de Operações Terminais:** clique em **Trilha de Auditoria** em uma operação finalizada (`CONFIRMADA` ou `REJEITADA`) para visualizar a linha do tempo cronológica de cada evento (`OPERACAO_SOLICITADA` → `SUBMETIDA_CENTRAL` → `POLL_PENDENTE` → `OPERACAO_CONFIRMADA` → `CONTA_RECEBIMENTO_ATUALIZADA`).
   - Abra a trilha da mesma operação finalizada uma **2ª vez** e observe nos logs do backend **`[CACHE MISS]` → `[CACHE PUT]` (TTL 10 min) → `[CACHE HIT]`** no Redis (operações ainda pendentes consultam sempre o PostgreSQL).
6. **Cenários de Erro, Rejeição e Circuit Breaker (Chaos Mode):** abra a aba **Simulador da Central** para alternar em tempo real entre:
   - `REJECT_ASYNC`: rejeição assíncrona com motivo exibido na tela e na trilha;
   - `TRANSIENT_POLL_ERROR_THEN_CONFIRM`: falha 503 transitória no 1º poll recuperada automaticamente com backoff exponencial + jitter;
   - `UNAVAILABLE_503`, `TIMEOUT_REGISTER` e `MALFORMED_RESPONSE`: falha explícita de integração (`FALHA_INTEGRACAO`) com botão **Retentar Operação** reutilizando a mesma `Idempotency-Key`. Ao provocar falhas técnicas consecutivas (`503`/timeout), o **Circuit Breaker** (`centralConvenios`) abre automaticamente (`OPEN` por 15s, visível em `http://localhost:8080/actuator/health` e `/actuator/circuitbreakers`), falhando rápido com `CIRCUIT_BREAKER_ABERTO` sem sobrecarregar a Central.

---

## Decisões Arquiteturais

Todas as decisões principais estão documentadas formalmente em [`docs/adr/`](docs/adr/):

1. **[ADR-001 — Central de Convênios como serviço Spring Boot separado](docs/adr/ADR-001-central-mock-separate-service.md):** garante fronteira HTTP real, timeouts de socket reais, serialização e isolamento de estado.
2. **[ADR-002 — PostgreSQL (Source of Truth) + Redis Streams + ZSET Delayed Retry + Reconciler](docs/adr/ADR-002-postgres-and-redis-streams-async-polling.md):**
   - PostgreSQL garante ACID, constraint `UNIQUE(idempotency_key)` e trilha de auditoria consultável.
   - Redis Streams (`Consumer Group`) desacopla o polling assíncrono das threads HTTP.
   - Redis Sorted Set (`ZSET`) com promoção atômica via **script Lua** implementa atraso preciso (`Retry-After` e backoff exponencial com jitter) sem bloquear consumers.
   - Um **Reconciler** periódico baseado no PostgreSQL mitiga *dual-write* caso o Redis fique indisponível ou reinicie.
   - A porta `PortabilityPollQueue` desacopla a regra de negócio da infraestrutura, permitindo o profile `local` sem Docker.
3. **[ADR-003 — Integridade via HMAC-SHA256 e Idempotência em 3 Camadas](docs/adr/ADR-003-hmac-integrity-and-idempotency.md):**
   - Assinatura HMAC-SHA256 com janela anti-replay (`X-Timestamp` + `X-Signature` + campo `assinatura` no corpo + verificação da assinatura de resposta da Central em tempo constante).
   - Idempotência combinando frontend (UUID por intenção), lock rápido Redis (`SET NX EX`), constraint `UNIQUE` no PostgreSQL e mapa idempotente na Central.
4. **[ADR-004 — Trilha de Auditoria Imutável (Append-Only)](docs/adr/ADR-004-append-only-audit-trail.md):**
   - Proteção em dupla camada: entidade `OperacaoEventoEntity` sem setters (`updatable = false`) com repositório restrito a `save` e leitura, além da **trigger PostgreSQL `trg_operacao_eventos_immutable`** bloqueando `UPDATE`/`DELETE` e **RLS** nas tabelas em `V3__postgres_audit_trigger_and_rls.sql`.
   - Transações de banco nunca envolvem chamadas HTTP à Central (`TransactionTemplate`), evitando retenção de conexões sob latência/timeout.
5. **Cache-Aside Seletivo no Redis (`PlatformCacheService`):**
   - Cache no catálogo de beneficiários (`portabilidade:cache:beneficiarios`, TTL 60s + evicção explícita ao cadastrar/resetar) e na trilha de operações em estado terminal (`portabilidade:cache:eventos:{id}`, TTL 10 min — dado 100% imutável), com degradação graciosa se o Redis oscilar.
   - A agenda de parcelas **não** é cacheada deliberadamente para evitar *stale read* sobre elegibilidade de parcelas.
6. **Observabilidade com Correlation ID (`X-Correlation-Id` via SLF4J MDC):**
   - Cada requisição recebe um UUID propagado nos logs (`[corr=<UUID>]`), nos headers HTTP entre `backend` ↔ `central-mock` e dentro das mensagens assíncronas do Redis Streams (`PollTaskMessage`).

---

## Bibliotecas Externas Utilizadas e Justificativas

| Módulo | Biblioteca | Justificativa |
|---|---|---|
| Backend | **Spring Boot 3.3 (Web, Data JPA, Data Redis, Validation, Actuator)** | Ecossistema maduro, `RestClient` fluente, integração nativa com Redis Streams e JPA |
| Backend / Central | **Springdoc OpenAPI (`springdoc-openapi-starter-webmvc-ui`)** | Documentação interativa Swagger UI (`/swagger-ui.html`) para testes locais e inspeção de contratos |
| Backend / Central | **Lombok** | Redução de boilerplate (`@RequiredArgsConstructor`, `@Slf4j`, `@Getter`), evitando `@Data`/`@Setter` em entidades JPA para preservar máquina de estados e imutabilidade da auditoria |
| Backend | **Flyway (`flyway-core`, `flyway-database-postgresql`)** | Versionamento determinístico do schema SQL compatível com PostgreSQL e H2 |
| Backend | **Resilience4j (`resilience4j-spring-boot3`)** | `@Retry` com backoff exponencial + `@CircuitBreaker` (janela de 6 chamadas, 50% de erro técnico abre por 15s, ignorando rejeições de negócio 422) com health indicator no Actuator |
| Backend (Test) | **WireMock Standalone 3.9** | Simulação fiel de HTTP (timeouts, 503, JSON malformado, `204 Retry-After` em cenários) nos testes automatizados |
| Backend | **PostgreSQL Driver + H2** | PostgreSQL como banco principal em produção/Docker; H2 em modo PostgreSQL para testes rápidos e profile `local` |
| Frontend | **React 18 + TypeScript + Vite** | Tipagem estrita ponta a ponta nos contratos de API e feedback rápido de desenvolvimento |
| Frontend | **TanStack Query (`@tanstack/react-query`)** | Cache declarativo, invalidação automática e polling inteligente enquanto houver operações pendentes |
| Frontend | **Tailwind CSS + Lucide React** | Interface limpa, responsiva e consistente com baixo overhead de CSS |

---

## Simulação e Integração com a Central de Convênios

O serviço `central-mock` implementa o contrato mínimo sugerido no enunciado acrescido de:
- Dados iniciais (*seed*) com 4 beneficiários e parcelas em diferentes estados (`ABERTA`, `LIQUIDADA`, `PORTADA`) para validar regras de elegibilidade, além do endpoint `POST /simulador/beneficiarios` para cadastrar novos beneficiários/convênios e gerar parcelas futuras dinamicamente;
- Validação rigorosa de **HMAC-SHA256** (cabeçalhos `X-Timestamp`/`X-Signature` e campo `assinatura` do payload) e assinatura das respostas (`X-Signature`);
- Controle de **idempotência próprio** por `Idempotency-Key`;
- Resposta `202 Accepted` + `{ protocolo }` seguida de `204 No Content` + `Retry-After` durante o processamento assíncrono até atingir `CONFIRMADA` (quando a própria agenda da Central atualiza status e conta de recebimento) ou `REJEITADA`;
- Endpoints `/simulador/config` e `/simulador/reset` para injetar falhas determinísticas (503, timeout, payload malformado, rejeição e erro transitório no poll).

---

## Documentação do Harness do Agente de IA

Conforme exigido pelo desafio, toda a governança de uso de IA está versionada no repositório:
- **[`AGENTS.md`](AGENTS.md):** regras arquiteturais, invariantes obrigatórios e critérios de verificação impostos ao agente;
- **[`docs/specs/01-domain-and-flows.md`](docs/specs/01-domain-and-flows.md)** e **[`docs/specs/02-api-contracts.md`](docs/specs/02-api-contracts.md):** especificações produzidas antes do código (*Spec-Driven Development*);
- **[`docs/adr/`](docs/adr/):** decisões arquiteturais e trade-offs;
- **[`docs/ai-harness/HARNESS-LOG.md`](docs/ai-harness/HARNESS-LOG.md):** registro dos prompts, refinamentos conduzidos pelo desenvolvedor, restrições e resultados de cada etapa.

---

## Trade-offs Considerados

- **HMAC simétrico vs. mTLS / ICP-Brasil:** HMAC-SHA256 com timestamp anti-replay atende ao desafio sem complexidade de PKI; em produção real com registradoras/centrais financeiras, evoluiria para mTLS + JWS assimétrico com rotação de chaves.
- **Redis Streams + ZSET vs. Kafka/RabbitMQ:** Redis Streams oferece consumer groups, baixa latência e operação simples no mesmo componente usado para o lock de idempotência; para altíssimo volume multi-região, Kafka ou RabbitMQ com delayed exchange seriam alternativas naturais.
- **Reconciler periódico vs. Debezium/CDC:** um job leve sobre `PENDENTE_CONFIRMACAO` resolve o risco de *dual-write* Postgres/Redis com simplicidade operacional; em larga escala, um Outbox com CDC (Debezium) reduziria latência e carga de leitura.
- **Cache-Aside seletivo vs. consistência forte na agenda:** cacheamos apenas catálogo cadastral (TTL curto + evicção explícita) e trilhas terminais imutáveis (`CONFIRMADA`/`REJEITADA`), mantendo a agenda sempre consultada em tempo real na Central para nunca operar sobre parcelas com status defasado (*stale read*).
- **Autenticação de usuários no frontend:** mantida fora de escopo para priorizar a integridade do domínio de portabilidade e segurança da integração B2B com a Central.

---

## O Que Faria Com Mais Tempo

1. **Testcontainers (PostgreSQL + Redis reais)** rodando no CI (GitHub Actions) para validar o fluxo completo do `RedisStreamPollQueueAdapter` (incluindo script Lua e `XAUTOCLAIM` de consumers órfãos) em containers efêmeros.
2. **Observabilidade completa:** OpenTelemetry (tracing distribuído correlacionando `traceId` entre Frontend → Backend → Redis Stream → Central Mock), métricas Prometheus/Micrometer (latência por endpoint da Central, taxa de retry, tamanho da DLQ) e logs estruturados em JSON.
3. **Webhooks / SSE (Server-Sent Events):** suporte opcional a callback assíncrono (webhook assinado) da Central além do polling, e push em tempo real via SSE/WebSocket para o frontend eliminar o polling HTTP da UI.
4. **Bulkhead (Resilience4j) + Painel de DLQ:** isolamento de pool de threads por integração externa e tela administrativa para inspecionar e reprocessar manualmente mensagens enviadas para `portabilidade:status-poll:dlq`.
5. **Autenticação OAuth2/JWT + RBAC** (papéis Operador, Auditor e Admin) vinculando o usuário autenticado a cada evento da trilha de auditoria.
