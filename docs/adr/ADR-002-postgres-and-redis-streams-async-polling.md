# ADR-002: PostgreSQL como Source of Truth + Redis Streams com Delayed Retry (ZSET) para Confirmação Assíncrona

- **Status:** Aceito
- **Data:** 2026-12-18

## Contexto
A confirmação da portabilidade na Central é assíncrona: a Central retorna `202 Accepted` com um `protocolo` e o status final (`CONFIRMADA` ou `REJEITADA`) chega posteriormente via polling (`GET /operacoes-portabilidade/{protocolo}`), podendo responder `204 No Content` com `Retry-After` ou sofrer falhas transitórias.

## Decisão
Adotar uma arquitetura híbrida combinando:
1. **PostgreSQL (Source of Truth):** armazena autorizações, operações, constraint `UNIQUE(idempotency_key)`, parcelas portadas e a trilha imutável `operacao_eventos`.
2. **Redis (Velocidade + Mensageria Assíncrona):**
   - Lock rápido de idempotência (`SET NX EX`) na entrada para conter rajadas/duplo clique simultâneo.
   - **Redis Streams** (`portabilidade:status-poll`) com **Consumer Group** (`portabilidade-workers`) para desacoplar o polling de status das threads HTTP.
   - **Redis Sorted Set (`ZSET`)** (`portabilidade:status-poll:delayed`) para agendamento de retries com `score = epochMillis` respeitando o header `Retry-After` ou backoff exponencial com jitter, promovido de volta ao Stream via script Lua atômico.
   - **Dead Letter Stream** (`portabilidade:status-poll:dlq`) para operações que excedem o limite de tentativas.
3. **Reconciler Periódico (Mitigação de Dual-Write):** job leve consulta operações `PENDENTE_CONFIRMACAO` estagnadas no PostgreSQL e republica no Redis Stream, garantindo entrega *at-least-once* mesmo em caso de queda ou reinício do Redis.
4. **Porta `PortabilityPollQueue`:** abstração que permite plugar `RedisStreamPollQueueAdapter` (padrão/Docker) ou `InMemoryPollQueueAdapter` (profile `local` / testes sem Docker).

## Alternativas Consideradas
1. **Apenas Redis sem banco relacional:** inadequado para dados financeiros duráveis, auditoria relacional e garantias ACID de idempotência.
2. **Apenas `@Async` / `ScheduledExecutorService` em memória:** perde tarefas em caso de restart e não escala horizontalmente.
3. **Kafka / RabbitMQ:** adicionariam maior complexidade operacional sem ganho proporcional ao escopo do desafio frente ao Redis Streams.

## Consequências
- **Positivas:** desacoplamento real de workers, respeito fiel a `Retry-After` sem bloquear threads, tolerância a restarts e narrativa arquitetural sólida.
- **Trade-offs:** exige coordenar dois datastores (PostgreSQL + Redis), mitigado pelo reconciliador periódico e pela idempotência dos workers.
