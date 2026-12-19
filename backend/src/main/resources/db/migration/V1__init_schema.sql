CREATE TABLE autorizacoes (
    id UUID PRIMARY KEY,
    beneficiario_id VARCHAR(64) NOT NULL,
    beneficiario_nome VARCHAR(160) NOT NULL,
    convenio_id VARCHAR(64) NOT NULL,
    central_autorizacao_id VARCHAR(80) NOT NULL UNIQUE,
    status VARCHAR(32) NOT NULL,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_autorizacoes_beneficiario ON autorizacoes (beneficiario_id);

CREATE TABLE operacoes_portabilidade (
    id UUID PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    beneficiario_id VARCHAR(64) NOT NULL,
    credor_cessionario VARCHAR(120) NOT NULL,
    protocolo_central VARCHAR(80),
    status VARCHAR(40) NOT NULL,
    conta_banco VARCHAR(16) NOT NULL,
    conta_agencia VARCHAR(24) NOT NULL,
    conta_numero VARCHAR(32) NOT NULL,
    conta_atualizada_em TIMESTAMP WITH TIME ZONE,
    motivo_rejeicao TEXT,
    erro_integracao TEXT,
    poll_attempts INTEGER NOT NULL DEFAULT 0,
    next_poll_at TIMESTAMP WITH TIME ZONE,
    valor_total NUMERIC(15, 2) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL,
    atualizado_em TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_operacoes_status_next_poll ON operacoes_portabilidade (status, next_poll_at);
CREATE INDEX idx_operacoes_beneficiario ON operacoes_portabilidade (beneficiario_id);

CREATE TABLE operacao_parcelas (
    id UUID PRIMARY KEY,
    operacao_id UUID NOT NULL REFERENCES operacoes_portabilidade(id),
    parcela_id VARCHAR(64) NOT NULL,
    convenio_origem_id VARCHAR(64) NOT NULL,
    valor NUMERIC(15, 2) NOT NULL,
    data_desconto DATE NOT NULL,
    conta_recebimento_atualizada BOOLEAN NOT NULL DEFAULT FALSE,
    conta_banco_destino VARCHAR(16),
    conta_agencia_destino VARCHAR(24),
    conta_numero_destino VARCHAR(32)
);

CREATE INDEX idx_operacao_parcelas_operacao ON operacao_parcelas (operacao_id);

CREATE TABLE operacao_eventos (
    id UUID PRIMARY KEY,
    operacao_id UUID NOT NULL REFERENCES operacoes_portabilidade(id),
    tipo_evento VARCHAR(64) NOT NULL,
    status_anterior VARCHAR(40),
    status_novo VARCHAR(40) NOT NULL,
    origem VARCHAR(40) NOT NULL,
    http_status INTEGER,
    detalhe TEXT NOT NULL,
    payload_resumo TEXT,
    ocorrido_em TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_operacao_eventos_operacao_tempo ON operacao_eventos (operacao_id, ocorrido_em);
