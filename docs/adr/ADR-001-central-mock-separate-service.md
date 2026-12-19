# ADR-001: Central de Convênios como Serviço Spring Boot Separado

- **Status:** Aceito
- **Data:** 2026-12-18

## Contexto
O desafio exige simular uma Central de Convênios externa com resposta assíncrona (`202` + protocolo), atraso de confirmação, verificação de integridade (HMAC) e falhas ocasionais (timeout, indisponibilidade, rejeição).

## Decisão
Implementar a Central como um **microserviço Spring Boot independente** (`central-mock` na porta `8081`), em vez de controllers mockados dentro do mesmo processo do `backend`.

## Alternativas Consideradas
1. **Endpoints no mesmo backend:** mais simples de iniciar, mas dilui a fronteira de rede, dificulta simular timeouts reais de socket e favorece acoplamento acidental de banco/estado.
2. **WireMock standalone:** bom para respostas estáticas, mas limitado para simular máquina de estados com agenda mutável (atualização de conta após confirmação) e idempotência com estado.

## Consequências
- **Positivas:** testa integração HTTP real (serialização JSON, headers HMAC, `Idempotency-Key`, `Retry-After`, timeouts reais de conexão/leitura) e mantém fronteira arquitetural limpa.
- **Trade-offs:** adiciona um segundo serviço Java para build e execução (mitigado pelo `docker-compose.yml` e instruções claras no `README.md`).
