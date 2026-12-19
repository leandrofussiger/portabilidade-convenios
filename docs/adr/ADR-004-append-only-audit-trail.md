# ADR-004: Trilha de Auditoria Imutável (Append-Only)

- **Status:** Aceito
- **Data:** 2026-12-18

## Contexto
O desafio exige que toda mudança de estado relevante de uma operação seja registrada de forma auditável e **não sobrescrita**, exibindo quando foi solicitada, quando mudou de status e qual foi o retorno da Central.

## Decisão
- Modelar a tabela `operacao_eventos` estritamente como **append-only**: o repositório expõe apenas inserção (`save`) e leitura ordenada (`findByOperacaoIdOrderByOcorridoEmAsc`), sem métodos de atualização ou deleção.
- Toda transição de estado na máquina de estados do domínio executa atomicamente (na mesma transação JPA) a atualização do estado corrente da operação e o `INSERT` do evento correspondente em `operacao_eventos`.
- Eventos intermediários relevantes (tentativas de polling com `204 Retry-After`, erros transitórios de rede, envio à DLQ e atualização da conta de recebimento) também são registrados como novos eventos.

## Consequências
- **Positivas:** rastreabilidade completa para auditoria financeira, depuração de integrações e reconstrução da linha do tempo na UI.
- **Trade-offs:** crescimento contínuo da tabela de eventos ao longo do tempo (em produção, mitigável com particionamento temporal por `ocorrido_em` e política de arquivamento frio).
