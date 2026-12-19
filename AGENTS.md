# AGENTS.md — Harness do Agente de IA

Este documento define as **regras, invariantes arquiteturais, restrições e critérios de verificação** utilizados para orientar o agente de IA na construção da **Plataforma de Portabilidade de Convênios de Desconto em Folha**.

---

## 1. Princípios de Engenharia (Spec-Driven Development)

1. **Especificação antes do código:** toda funcionalidade deve obedecer aos contratos e regras definidos em `docs/specs/` e às decisões em `docs/adr/`.
2. **Separação clara de fronteiras:**
   - `central-mock/` simula um sistema externo independente (porta `8081`). O `backend/` **nunca** compartilha banco, memória ou código de estado interno com o `central-mock/`.
   - O `backend/` (porta `8080`) comunica-se com a Central exclusivamente via HTTP/JSON assinado.
3. **Código limpo e testável:** separar regras de negócio (`domain` / `application`) de detalhes de infraestrutura (`infrastructure`) e transporte HTTP (`api`).

---

## 2. Invariantes Inegociáveis

### 2.1 Integridade e Assinatura (HMAC-SHA256)
- Toda requisição mutável enviada pelo `backend` à Central (`POST /autorizacoes` e `POST /operacoes-portabilidade`) deve carregar assinatura **HMAC-SHA256** calculada sobre payload canônico + timestamp (`X-Timestamp`, `X-Signature` e campo `assinatura` no corpo quando previsto pelo contrato).
- A Central **deve rejeitar** com HTTP `401 Unauthorized` requisições sem assinatura, com assinatura inválida ou fora da janela anti-replay configurável.
- A Central também assina suas respostas de status (`X-Signature`), permitindo verificação de integridade pelo `backend`.

### 2.2 Idempotência Ponta a Ponta
- O registro de operação exige o header `Idempotency-Key` (UUID gerado pelo cliente/frontend por intenção de operação).
- No `backend`: proteção dupla via lock rápido no Redis (`SET NX EX`) + constraint `UNIQUE (idempotency_key)` no PostgreSQL. Reenvios com a mesma chave retornam a operação já registrada sem gerar duplicidade.
- Na `central-mock`: controle de idempotência próprio por `Idempotency-Key`, retornando o mesmo `protocolo` em reenvios.

### 2.3 Padrão Assíncrono com Retry & Backoff
- A Central responde imediatamente `202 Accepted` com `{ "protocolo": "..." }`.
- O `backend` **nunca** bloqueia threads HTTP aguardando confirmação (proibido `Thread.sleep` em controllers ou polling síncrono na requisição).
- O acompanhamento de status ocorre via **Worker Assíncrono** consumindo fila em **Redis Streams** (`portabilidade:status-poll`, Consumer Group `portabilidade-workers`) com reagendamento via **Redis Sorted Set (`ZSET`)** respeitando o header `Retry-After` (em respostas `204 No Content`) ou backoff exponencial com jitter.
- Um reconciliador periódico baseado no PostgreSQL garante entrega *at-least-once* caso haja falha entre persistência no banco e publicação no Redis (mitigação de *dual-write*).
- Para execução local sem Docker/Redis, o adaptador de fila abstrai o transporte atrás da porta `PortabilityPollQueue`, oferecendo `RedisStreamPollQueueAdapter` (padrão) e `InMemoryPollQueueAdapter` (profile `local`).

### 2.4 Trilha de Auditoria Imutável (Append-Only)
- Toda mudança relevante de estado de uma operação deve gerar um novo registro na tabela `operacao_eventos`.
- **Proibido** executar `UPDATE` ou `DELETE` em `operacao_eventos`.
- Cada evento registra: `id`, `operacao_id`, `tipo_evento`, `status_anterior`, `status_novo`, `origem`, `http_status`, `detalhe`, `payload_resumo` e `ocorrido_em`.

### 2.5 Tratamento Explícito de Erros de Integração
- Timeout, indisponibilidade (`503`/erro de conexão), assinatura inválida (`401`), resposta inesperada/malformada e rejeição de negócio (`REJEITADA`) devem ser tratados explicitamente, registrados na trilha de auditoria e exibidos de forma clara ao usuário no frontend.

---

## 3. Critérios Mínimos de Testes Automatizados

Antes de considerar qualquer etapa concluída, devem existir testes automatizados cobrindo:
1. **Idempotência:** reenvio da mesma `Idempotency-Key` (sequencial e concorrente) não duplica operação local nem na Central.
2. **Assinatura HMAC:** assinatura válida aceita; payload adulterado ou assinatura incorreta rejeitados.
3. **Máquina de Estados & Auditoria:** transições válidas atualizam status e conta de recebimento; transições inválidas são bloqueadas; trilha de eventos preserva todo o histórico sem sobrescrita.
4. **Falhas de Integração & Assincronismo:** timeout, `503`, payload malformado, `204 + Retry-After` seguido de `CONFIRMADA`, e retorno `REJEITADA` com motivo.

---

## 4. Restrições de Segurança e Boas Práticas
- Não hardcodar credenciais reais de produção; usar variáveis de ambiente com defaults explícitos apenas para ambiente local/demo.
- Todas as migrations SQL devem ser versionadas via Flyway (`V1__...`, `V2__...`).
- Toda decisão arquitetural relevante e interação significativa com IA deve ser documentada em `docs/adr/` e `docs/ai-harness/HARNESS-LOG.md`.
