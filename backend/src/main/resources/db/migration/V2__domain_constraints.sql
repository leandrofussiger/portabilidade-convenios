-- Constraints de integridade de dominio (compativeis com PostgreSQL e H2)

ALTER TABLE autorizacoes
    ADD CONSTRAINT chk_autorizacoes_status
    CHECK (status IN ('ATIVA', 'REVOGADA'));

ALTER TABLE operacoes_portabilidade
    ADD CONSTRAINT chk_operacoes_status
    CHECK (status IN ('SOLICITADA', 'PENDENTE_CONFIRMACAO', 'CONFIRMADA', 'REJEITADA', 'FALHA_INTEGRACAO'));

ALTER TABLE operacoes_portabilidade
    ADD CONSTRAINT chk_operacoes_valor_total_positivo
    CHECK (valor_total > 0);

ALTER TABLE operacoes_portabilidade
    ADD CONSTRAINT chk_operacoes_poll_attempts_nao_negativo
    CHECK (poll_attempts >= 0);

ALTER TABLE operacao_parcelas
    ADD CONSTRAINT chk_operacao_parcelas_valor_positivo
    CHECK (valor > 0);

ALTER TABLE operacao_eventos
    ADD CONSTRAINT chk_operacao_eventos_origem
    CHECK (origem IN ('PLATAFORMA', 'CENTRAL_CONVENIOS', 'WORKER_ASSINCRONO', 'RECONCILER'));
