# Especificação Funcional e de Domínio — Plataforma de Portabilidade de Convênios

## 1. Visão Geral

A plataforma permite que a empresa atue como **nova credora (cessionária)** de convênios de desconto em folha, conectando-se a uma **Central de Convênios** externa (simulada pelo serviço `central-mock`) para:

1. Capturar a autorização (*opt-in*) do beneficiário;
2. Consultar e exibir sua agenda de descontos futuros;
3. Selecionar parcelas elegíveis e registrar a operação de portabilidade com conta de recebimento de destino;
4. Acompanhar de forma assíncrona a confirmação junto à Central (com retry e backoff);
5. Atualizar a conta de recebimento após a confirmação;
6. Exibir trilha de auditoria imutável de todos os eventos da operação e tratar rejeições/falhas de integração.

---

## 2. Mapeamento de Requisitos

| ID | Requisito | Implementação |
|---|---|---|
| RF-01 | Registrar autorização (*opt-in*) vinculada a identificador único | `POST /api/autorizacoes` → persiste local e registra na Central (`POST /autorizacoes`), retornando `autorizacaoId` único |
| RF-02 | Consultar agenda de descontos futuros (valor, data, convênio origem, status) | `GET /api/beneficiarios/{beneficiarioId}/agenda` → valida opt-in ativo, consulta Central, enriquece com conta atualizada local |
| RF-03 | Selecionar 1+ parcelas elegíveis e iniciar portabilidade com conta destino | `POST /api/operacoes` com `Idempotency-Key` → valida elegibilidade (`ABERTA`), assina payload (HMAC) e submete à Central |
| RF-04 | Acompanhar status assíncrono (`PENDENTE`, `CONFIRMADA`, `REJEITADA`) | Worker assíncrono via Redis Streams + ZSET Delayed Retry consultando `GET /operacoes-portabilidade/{protocolo}` |
| RF-05 | Exibir trilha de eventos imutável por operação | Tabela *append-only* `operacao_eventos` exposta em `GET /api/operacoes/{id}/eventos` e timeline no frontend |
| RF-06 | Tratar e exibir rejeição ou falha de integração | Estados `REJEITADA` e `FALHA_INTEGRACAO`, código/motivo amigável + detalhes técnicos na trilha + ação de retentativa quando aplicável |
| RF-07 | Atualizar conta de recebimento após confirmação | Ao confirmar, registra conta destino nas parcelas portadas (`parcelas_portadas`) e grava evento `CONTA_RECEBIMENTO_ATUALIZADA` |

---

## 3. Máquina de Estados da Operação

```mermaid
stateDiagram-v2
    [*] --> SOLICITADA: POST /api/operacoes (Idempotency-Key)
    SOLICITADA --> PENDENTE_CONFIRMACAO: Central responde 202 + protocolo
    SOLICITADA --> REJEITADA: Central rejeita imediatamente (422)
    SOLICITADA --> FALHA_INTEGRACAO: Timeout / 503 / 401 / Payload invalido

    PENDENTE_CONFIRMACAO --> PENDENTE_CONFIRMACAO: Poll retorna 204 Retry-After ou PENDENTE (reagenda ZSET)
    PENDENTE_CONFIRMACAO --> CONFIRMADA: Poll retorna CONFIRMADA -> atualiza conta de recebimento
    PENDENTE_CONFIRMACAO --> REJEITADA: Poll retorna REJEITADA + motivoRejeicao
    PENDENTE_CONFIRMACAO --> FALHA_INTEGRACAO: Maximo de tentativas excedido -> envia para DLQ

    FALHA_INTEGRACAO --> PENDENTE_CONFIRMACAO: Retentativa manual (se ja possui protocolo)
    FALHA_INTEGRACAO --> SOLICITADA: Reenvio controlado (se falhou antes do protocolo)

    CONFIRMADA --> [*]
    REJEITADA --> [*]
```

### Regras de Transição
- `CONFIRMADA` e `REJEITADA` são **estados terminais** — nenhuma transição posterior é permitida (`IllegalStateTransitionException`).
- `CONTA_RECEBIMENTO_ATUALIZADA` só ocorre no momento em que a operação transiciona para `CONFIRMADA`.
- Toda transição gera obrigatoriamente 1 registro imutável em `operacao_eventos`.

---

## 4. Modelo de Dados (PostgreSQL)

### `autorizacoes`
- `id` (UUID, PK)
- `beneficiario_id` (VARCHAR, NOT NULL)
- `beneficiario_nome` (VARCHAR, NOT NULL)
- `convenio_id` (VARCHAR, NOT NULL)
- `central_autorizacao_id` (VARCHAR, UNIQUE, NOT NULL)
- `status` (`ATIVA`, `REVOGADA`)
- `criado_em` (TIMESTAMPTZ)

### `operacoes_portabilidade`
- `id` (UUID, PK)
- `idempotency_key` (VARCHAR, **UNIQUE**, NOT NULL)
- `beneficiario_id` (VARCHAR, NOT NULL)
- `credor_cessionario` (VARCHAR, NOT NULL)
- `protocolo_central` (VARCHAR, NULL até confirmação do `202`)
- `status` (`SOLICITADA`, `PENDENTE_CONFIRMACAO`, `CONFIRMADA`, `REJEITADA`, `FALHA_INTEGRACAO`)
- `conta_banco` (VARCHAR, NOT NULL)
- `conta_agencia` (VARCHAR, NOT NULL)
- `conta_numero` (VARCHAR, NOT NULL)
- `conta_atualizada_em` (TIMESTAMPTZ, NULL até confirmação)
- `motivo_rejeicao` (TEXT, NULL)
- `erro_integracao` (TEXT, NULL)
- `poll_attempts` (INT, DEFAULT 0)
- `next_poll_at` (TIMESTAMPTZ, NULL)
- `valor_total` (NUMERIC(15,2), NOT NULL)
- `version` (BIGINT — optimistic locking `@Version`)
- `criado_em` (TIMESTAMPTZ)
- `atualizado_em` (TIMESTAMPTZ)

### `operacao_parcelas`
- `id` (UUID, PK)
- `operacao_id` (UUID, FK → `operacoes_portabilidade`)
- `parcela_id` (VARCHAR, NOT NULL)
- `convenio_origem_id` (VARCHAR, NOT NULL)
- `valor` (NUMERIC(15,2), NOT NULL)
- `data_desconto` (DATE, NOT NULL)
- `conta_recebimento_atualizada` (BOOLEAN, DEFAULT FALSE)
- `conta_banco_destino` (VARCHAR)
- `conta_agencia_destino` (VARCHAR)
- `conta_numero_destino` (VARCHAR)

### `operacao_eventos` (Append-Only — Trilha de Auditoria)
- `id` (UUID, PK)
- `operacao_id` (UUID, FK → `operacoes_portabilidade`)
- `tipo_evento` (`OPERACAO_SOLICITADA`, `SUBMETIDA_CENTRAL`, `POLL_PENDENTE`, `POLL_ERRO_TRANSITORIO`, `OPERACAO_CONFIRMADA`, `CONTA_RECEBIMENTO_ATUALIZADA`, `OPERACAO_REJEITADA`, `FALHA_INTEGRACAO`, `ENVIADA_DLQ`, `RETENTATIVA_INICIADA`)
- `status_anterior` (VARCHAR, NULL no primeiro evento)
- `status_novo` (VARCHAR, NOT NULL)
- `origem` (`PLATAFORMA`, `CENTRAL_CONVENIOS`, `WORKER_ASSINCRONO`, `RECONCILER`)
- `http_status` (INT, NULL)
- `detalhe` (TEXT, NOT NULL)
- `payload_resumo` (TEXT, NULL)
- `ocorrido_em` (TIMESTAMPTZ, NOT NULL)
