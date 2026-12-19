# ADR-003: Integridade via HMAC-SHA256 e Idempotência em Camadas

- **Status:** Aceito
- **Data:** 2026-12-18

## Contexto
A comunicação com a Central de Convênios exige verificação de integridade das mensagens e garantia de idempotência para impedir operações duplicadas em cenários de duplo clique, falha de rede ou retry.

## Decisão
### 1. Assinatura HMAC-SHA256
- O segredo compartilhado é injetado via configuração (`CENTRAL_HMAC_SECRET`).
- Requisições enviam `X-Timestamp` e `X-Signature` calculados sobre `METHOD\nPATH\nTIMESTAMP\nBODY`.
- Adicionalmente, `POST /operacoes-portabilidade` preenche o campo `assinatura` do corpo JSON com o HMAC-SHA256 dos campos canônicos da operação (`beneficiarioId|parcelasOrdenadas|credorCessionario|banco|agencia|conta`), atendendo literalmente o contrato sugerido no enunciado.
- A Central valida a janela temporal (±5 min) e compara assinaturas em tempo constante (`MessageDigest.isEqual`) para mitigar *timing attacks*.

### 2. Idempotência em 3 Camadas
1. **Frontend:** gera UUID `Idempotency-Key` por intenção de operação (reutilizado em retries da mesma tentativa e renovado após conclusão/edição) e desabilita o botão durante o envio.
2. **Backend:** lock temporário no Redis (`SET NX EX`) + índice `UNIQUE (idempotency_key)` no PostgreSQL. Em caso de colisão ou reenvio, retorna a operação existente de forma idempotente (inclusive tratando `DataIntegrityViolationException` sob alta concorrência).
3. **Central Mock:** mantém mapa concorrente por `Idempotency-Key`, retornando sempre o mesmo `protocolo` quando recebe uma solicitação repetida.

## Consequências
- **Positivas:** elimina duplicidade tanto local quanto remota mesmo sob requisições concorrentes e protege mensagens contra adulteração em trânsito.
- **Trade-offs:** HMAC simétrico exige gerenciamento seguro de segredo compartilhado; em produção evoluiria para mTLS + assinatura assimétrica ICP-Brasil/JWS.
