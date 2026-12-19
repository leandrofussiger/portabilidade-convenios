# Contratos de API — Central de Convênios (Mock) e Backend da Plataforma

## 1. Central de Convênios (`central-mock` — Porta `8081`)

### Assinatura HMAC-SHA256
Para garantir integridade nas chamadas entre a Plataforma e a Central:
- Header `X-Timestamp`: ISO-8601 UTC ou epoch seconds (janela anti-replay: ±5 minutos).
- Header `X-Signature`: `HMAC_SHA256(secret, method + "\n" + path + "\n" + timestamp + "\n" + canonicalBody)` codificado em Hex minúsculo.
- No endpoint `POST /operacoes-portabilidade`, o campo `assinatura` do payload JSON também carrega a assinatura HMAC canônica dos dados da operação (`beneficiarioId|parcelasOrdenadas|credorCessionario|banco|agencia|conta`), garantindo aderência exata ao contrato sugerido no enunciado.

---

### 1.1 Registrar Autorização (Opt-in)
`POST /autorizacoes`
Headers: `X-Timestamp`, `X-Signature`

Request:
```json
{
  "beneficiarioId": "BEN-001",
  "convenioId": "CONV-INSS-01"
}
```
Response `201 Created`:
```json
{
  "autorizacaoId": "AUT-9f1b2c3d",
  "beneficiarioId": "BEN-001",
  "convenioId": "CONV-INSS-01",
  "status": "ATIVA",
  "criadoEm": "2026-12-18T16:00:00Z"
}
```

### 1.2 Consultar Agenda de Descontos
`GET /beneficiarios/{beneficiarioId}/agenda`

Response `200 OK`:
```json
[
  {
    "parcelaId": "PARC-001-01",
    "convenioId": "CONV-INSS-01",
    "valor": 450.00,
    "dataDesconto": "2027-01-10",
    "status": "ABERTA",
    "credorAtual": "BANCO_ORIGEM_SA",
    "contaRecebimento": {
      "banco": "001",
      "agencia": "1234",
      "conta": "99887-1"
    }
  }
]
```
> Retorna `403 Forbidden` se o beneficiário não possuir autorização (opt-in) ativa na Central.

### 1.3 Registrar Operação de Portabilidade
`POST /operacoes-portabilidade`
Headers: `Idempotency-Key`, `X-Timestamp`, `X-Signature`

Request:
```json
{
  "beneficiarioId": "BEN-001",
  "parcelas": ["PARC-001-01", "PARC-001-02"],
  "credorCessionario": "NOVA_CREDORA_FINTECH_SA",
  "contaRecebimento": {
    "banco": "341",
    "agencia": "0001",
    "conta": "123456-7"
  },
  "assinatura": "<hmac-sha256-hex>"
}
```
Response `202 Accepted`:
```json
{
  "protocolo": "PROT-20261218-8F3A1C"
}
```
Erros simuláveis:
- `401 Unauthorized`: assinatura HMAC inválida ou ausente
- `403 Forbidden`: beneficiário sem opt-in ativo
- `422 Unprocessable Entity`: parcela inelegível ou inexistente
- `503 Service Unavailable`: indisponibilidade simulada da Central
- Delay acima do timeout do cliente: timeout simulado

### 1.4 Consultar Status da Operação
`GET /operacoes-portabilidade/{protocolo}`

- Enquanto `PENDENTE`: retorna `204 No Content` com header `Retry-After: 2` (ou `200 OK` com `{ "status": "PENDENTE", "motivoRejeicao": null }` conforme modo configurado).
- Quando concluída (`200 OK` + header `X-Signature` da resposta):
```json
{
  "status": "CONFIRMADA",
  "motivoRejeicao": null
}
```
ou
```json
{
  "status": "REJEITADA",
  "motivoRejeicao": "Parcela bloqueada por averbacao judicial no convenio de origem"
}
```

### 1.5 Controle do Simulador (Para Demonstração e Testes)
- `GET /simulador/config` — retorna o cenário atual da Central
- `PUT /simulador/config` — alterna o comportamento da Central:
  - `mode`: `NORMAL_CONFIRM` | `REJECT_ASYNC` | `TIMEOUT_REGISTER` | `UNAVAILABLE_503` | `MALFORMED_RESPONSE` | `TRANSIENT_POLL_ERROR_THEN_CONFIRM`
  - `confirmationDelayMs`: atraso em ms até sair de `PENDENTE` (padrão: `4000`)
  - `retryAfterSeconds`: valor do header `Retry-After` em `204` (padrão: `2`)
  - `rejectReason`: mensagem de rejeição customizável
- `POST /simulador/reset` — restaura dados iniciais (seed) e configuração padrão.

---

## 2. Backend da Plataforma (`backend` — Porta `8080`)

- `GET /api/beneficiarios` — lista catálogo de beneficiários disponíveis para simulação + status de opt-in.
- `GET /api/autorizacoes` — lista autorizações (opt-in) registradas.
- `POST /api/autorizacoes` — registra opt-in na Central e persiste localmente.
- `GET /api/beneficiarios/{beneficiarioId}/agenda` — consulta agenda futura do beneficiário autorizado.
- `GET /api/operacoes` — lista operações de portabilidade (mais recentes primeiro).
- `GET /api/operacoes/{id}` — detalhes completos da operação (parcelas, conta de recebimento, status, protocolo, erro/motivo).
- `GET /api/operacoes/{id}/eventos` — trilha de auditoria imutável (append-only) ordenada cronologicamente.
- `POST /api/operacoes` (Header obrigatório `Idempotency-Key`) — inicia operação de portabilidade de forma idempotente.
- `POST /api/operacoes/{id}/retentar` — reprocessa operação em `FALHA_INTEGRACAO` (mantendo trilha auditável e sem duplicar protocolo).
- `GET /api/simulador/config`, `PUT /api/simulador/config`, `POST /api/simulador/reset` — proxy seguro para o painel de demonstração no frontend controlar cenários da Central sem expor CORS complexo.
