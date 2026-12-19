# Log do Harness de IA — Construção da Plataforma de Portabilidade

Este documento registra **como a IA foi estruturada, restringida e utilizada** durante todo o ciclo de desenvolvimento da solução, atendendo explicitamente ao requisito de avaliação do enunciado.

---

## 1. Configuração do Harness (Spec-Driven + Guardrails)

Antes da geração de qualquer código de produção, estabelecemos um harness explícito composto por:
- **Regras globais do agente (`AGENTS.md`):** invariantes obrigatórios de HMAC-SHA256, idempotência ponta a ponta, workers assíncronos sem bloqueio de thread HTTP, auditoria *append-only* e cobertura mínima de testes.
- **Especificações versionadas (`docs/specs/`):** requisitos mapeados 1:1 com o enunciado, máquina de estados formal e contratos HTTP completos.
- **Registros de Decisão Arquitetural (`docs/adr/`):** registro dos trade-offs avaliados junto ao desenvolvedor antes da codificação.

---

## 2. Histórico de Decisões e Interações (Prompts, Restrições e Resultados)

### Etapa 1 — Análise do Enunciado e Desenho Arquitetural
- **Prompt inicial do desenvolvedor:** leitura integral do desafio técnico (PDF) e estruturação da arquitetura em **Java + Spring Boot** e **React + TypeScript** obedecendo rigorosamente o enunciado.
- **Restrições definidas:**
  - Separar o mock da Central de Convênios em serviço independente (`central-mock` na porta `8081`) para simular fronteira real de rede.
  - Garantir assinatura HMAC, idempotência ponta a ponta e trilha imutável.
- **Refinamento conduzido pelo desenvolvedor (Trade-off Crítico):**
  - *Proposta do desenvolvedor:* adotar **Redis Streams** com controle de idempotência e worker assíncrono para o acompanhamento de confirmação da Central.
  - *Análise crítica gerada pelo harness:* aprovada a adoção de Redis Streams, identificando e mitigando 3 riscos reais de sistemas financeiros distribuídos:
    1. Manter **PostgreSQL** como *Source of Truth* durável (usando Redis para lock rápido de entrada + mensageria dos workers);
    2. Combinar **Redis Stream + ZSET Delayed Retry** (com promoção atômica via Lua) para respeitar `Retry-After` e backoff exponencial com jitter sem bloquear consumers;
    3. Adicionar **Reconciler** periódico baseado no PostgreSQL para mitigar *dual-write* caso o Redis reinicie.
- **Resultado:** arquitetura consolidada em `ADR-001` a `ADR-004` e `docs/specs/`.

### Etapa 2 — Implementação do `central-mock` (Porta 8081)
- **Restrições aplicadas:** respeitar integralmente o contrato mínimo do enunciado (`POST /autorizacoes`, `GET /beneficiarios/{id}/agenda`, `POST /operacoes-portabilidade`, `GET /operacoes-portabilidade/{protocolo}`), exigir HMAC-SHA256 com comparação em tempo constante (`MessageDigest.isEqual`), implementar idempotência própria por `Idempotency-Key` e oferecer controle determinístico de falhas (`/simulador/config`).
- **Resultado:** microserviço independente criado em `central-mock/` com seed realista de 4 beneficiários, retorno `202` + `204 Retry-After`, atualização da conta na agenda após confirmação e testes MockMvc em `CentralControllerTest`.

### Etapa 3 — Implementação do `backend` (Spring Boot 3 + PostgreSQL + Redis Streams)
- **Restrições aplicadas:**
  - Transações curtas via `TransactionTemplate` (nunca envolver chamada HTTP à Central dentro de transação JPA).
  - Máquina de estados explícita no domínio (`OperacaoStatus.canTransitionTo`) bloqueando mutações após estados terminais (`CONFIRMADA` / `REJEITADA`).
  - Repositório `OperacaoEventoRepository` estendendo `Repository` (sem `delete`/`update`) para impor *append-only* em tempo de compilação.
  - Porta `PortabilityPollQueue` com adaptador principal `RedisStreamPollQueueAdapter` (Consumer Group + ZSET Delayed + script Lua + DLQ) e adaptador secundário `InMemoryPollQueueAdapter` para profile `local` e testes rápidos.
- **Resultado:** backend completo em `backend/` com migrations Flyway (`V1__init_schema.sql`), Resilience4j retry, HMAC em requisições/respostas e reconciliador anti-*dual-write*.

### Etapa 4 — Testes Automatizados dos Cenários Críticos
- **Restrições aplicadas:** cobrir obrigatoriamente idempotência concorrente e sequencial, HMAC, máquina de estados, trilha imutável, fluxo `204 Retry-After → CONFIRMADA`, rejeição assíncrona, indisponibilidade 503 com retentativa controlada, timeout, payload malformado e adaptador Redis Streams.
- **Achados reais capturados durante a execução dos testes:**
  1. Adicionada flag `portabilidade.async.scheduler-enabled` (`false` no profile `test`) para eliminar condição de corrida entre schedulers automáticos e asserções determinísticas passo a passo no `PortabilidadeIntegrationTest`.
  2. O teste de timeout com WireMock revelou que o `RestClient` do Spring Boot 3 pode encapsular `SocketTimeoutException` durante a leitura do corpo em `RestClientException` (e não `ResourceAccessException`), o que classificava incorretamente o erro como não-retentável. Corrigido em `CentralConveniosClient.translateException` inspecionando a cadeia de causas (`SocketTimeoutException`/`IOException`), garantindo classificação `CENTRAL_TIMEOUT` retentável.
- **Resultado:** **16/16 testes passando** (`central-mock`: 2/2; `backend`: 14/14).

### Etapa 5 — Frontend React + TypeScript
- **Restrições aplicadas:** tipagem estrita TypeScript (`strict: true`), proteção contra duplo clique com `Idempotency-Key` visível e botão para demonstração de reenvio idempotente, polling automático com TanStack Query apenas enquanto houver operações pendentes, drawer de trilha de auditoria imutável e painel de controle do simulador da Central.
- **Resultado:** SPA completa em `frontend/`, validada com `tsc -b && vite build`.

### Etapa 6 — Orquestração Docker Compose, Swagger/Lombok, Observabilidade, Banco PostgreSQL/Supabase e Cache Redis
- **Restrições aplicadas:**
  - Execução com 1 comando (`docker compose up --build`), healthchecks entre serviços, `.dockerignore` por módulo e proxy Nginx no frontend para `/api/*`;
  - Documentação interativa OpenAPI 3 (`springdoc-openapi-starter-webmvc-ui`) nos dois serviços Spring Boot e uso criterioso de **Lombok** (`@RequiredArgsConstructor`, `@Slf4j`, `@Getter` sem `@Data`/`@Setter` em entidades JPA);
  - Endurecimento PostgreSQL/Supabase (`V2__domain_constraints.sql`, `V3__postgres_audit_trigger_and_rls.sql` com trigger `append-only` em `operacao_eventos`, índice parcial para pendentes e RLS bloqueando `anon`/`authenticated`);
  - Rastreamento distribuído por **Correlation ID (`X-Correlation-Id` UUID via SLF4J MDC)** propagado entre `backend` → `central-mock` e através das mensagens assíncronas do **Redis Streams / ZSET**;
  - **Cache-Aside no Redis** com degradação graciosa apenas onde é seguro (catálogo de beneficiários com TTL 60s + evicção explícita e trilha de auditoria de operações em estado terminal com TTL 10 min), mantendo a agenda sem cache para evitar *stale read*;
  - Funcionalidade extra no simulador para criação de novos beneficiários + agenda futura (`POST /simulador/beneficiarios`) com gerador de CPF válido no frontend;
  - **Resilience4j `@CircuitBreaker` + `@Retry`** em `CentralConveniosClient.registrarOperacao` (registrando apenas `RetryableCentralException` para que rejeições de negócio `422` não abram o disjuntor, com fallback explícito `CIRCUIT_BREAKER_ABERTO` e health indicator em `/actuator/health` e `/actuator/circuitbreakers`);
  - Diagrama vetorial de System Design separado por operação (`docs/diagrams/system-design.svg` e `.png`).
- **Resultado:** **22/22 testes automatizados passando** (`central-mock`: 3/3; `backend`: 19/19, incluindo validação *fail-fast* do Circuit Breaker aberto e garantia de que rejeição `422` não abre o disjuntor), build TypeScript/Vite limpo (`0` erros), validação ao vivo contra PostgreSQL 17 (Supabase) + Redis Streams TLS (Upstash) e validação em containers Docker Compose.
