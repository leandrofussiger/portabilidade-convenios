-- ============================================================================
-- Script Consolidado PostgreSQL / Supabase
-- Plataforma de Portabilidade de Convenios de Desconto em Folha
-- ============================================================================

-- 1. Tabelas principais
CREATE TABLE IF NOT EXISTS public.autorizacoes (
    id UUID PRIMARY KEY,
    beneficiario_id VARCHAR(64) NOT NULL,
    beneficiario_nome VARCHAR(160) NOT NULL,
    convenio_id VARCHAR(64) NOT NULL,
    central_autorizacao_id VARCHAR(80) NOT NULL UNIQUE,
    status VARCHAR(32) NOT NULL CHECK (status IN ('ATIVA', 'REVOGADA')),
    criado_em TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS public.operacoes_portabilidade (
    id UUID PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    beneficiario_id VARCHAR(64) NOT NULL,
    credor_cessionario VARCHAR(120) NOT NULL,
    protocolo_central VARCHAR(80),
    status VARCHAR(40) NOT NULL CHECK (status IN ('SOLICITADA', 'PENDENTE_CONFIRMACAO', 'CONFIRMADA', 'REJEITADA', 'FALHA_INTEGRACAO')),
    conta_banco VARCHAR(16) NOT NULL,
    conta_agencia VARCHAR(24) NOT NULL,
    conta_numero VARCHAR(32) NOT NULL,
    conta_atualizada_em TIMESTAMPTZ,
    motivo_rejeicao TEXT,
    erro_integracao TEXT,
    poll_attempts INTEGER NOT NULL DEFAULT 0 CHECK (poll_attempts >= 0),
    next_poll_at TIMESTAMPTZ,
    valor_total NUMERIC(15, 2) NOT NULL CHECK (valor_total > 0),
    version BIGINT NOT NULL DEFAULT 0,
    criado_em TIMESTAMPTZ NOT NULL,
    atualizado_em TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS public.operacao_parcelas (
    id UUID PRIMARY KEY,
    operacao_id UUID NOT NULL REFERENCES public.operacoes_portabilidade(id),
    parcela_id VARCHAR(64) NOT NULL,
    convenio_origem_id VARCHAR(64) NOT NULL,
    valor NUMERIC(15, 2) NOT NULL CHECK (valor > 0),
    data_desconto DATE NOT NULL,
    conta_recebimento_atualizada BOOLEAN NOT NULL DEFAULT FALSE,
    conta_banco_destino VARCHAR(16),
    conta_agencia_destino VARCHAR(24),
    conta_numero_destino VARCHAR(32)
);

CREATE TABLE IF NOT EXISTS public.operacao_eventos (
    id UUID PRIMARY KEY,
    operacao_id UUID NOT NULL REFERENCES public.operacoes_portabilidade(id),
    tipo_evento VARCHAR(64) NOT NULL,
    status_anterior VARCHAR(40),
    status_novo VARCHAR(40) NOT NULL,
    origem VARCHAR(40) NOT NULL CHECK (origem IN ('PLATAFORMA', 'CENTRAL_CONVENIOS', 'WORKER_ASSINCRONO', 'RECONCILER')),
    http_status INTEGER,
    detalhe TEXT NOT NULL,
    payload_resumo TEXT,
    ocorrido_em TIMESTAMPTZ NOT NULL
);

-- 2. Indices
CREATE INDEX IF NOT EXISTS idx_autorizacoes_beneficiario ON public.autorizacoes (beneficiario_id);
CREATE INDEX IF NOT EXISTS idx_operacoes_status_next_poll ON public.operacoes_portabilidade (status, next_poll_at);
CREATE INDEX IF NOT EXISTS idx_operacoes_beneficiario ON public.operacoes_portabilidade (beneficiario_id);
CREATE INDEX IF NOT EXISTS idx_operacoes_pendentes_reconcile
    ON public.operacoes_portabilidade (atualizado_em, next_poll_at)
    WHERE status = 'PENDENTE_CONFIRMACAO';
CREATE INDEX IF NOT EXISTS idx_operacao_parcelas_operacao ON public.operacao_parcelas (operacao_id);
CREATE INDEX IF NOT EXISTS idx_operacao_eventos_operacao_tempo ON public.operacao_eventos (operacao_id, ocorrido_em);

-- 3. Trigger de imutabilidade (append-only) na trilha de auditoria
CREATE OR REPLACE FUNCTION public.prevent_operacao_eventos_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = ''
AS $$
BEGIN
    RAISE EXCEPTION 'Tabela operacao_eventos e estritamente append-only (operacao % bloqueada)', TG_OP;
END;
$$;

DROP TRIGGER IF EXISTS trg_operacao_eventos_immutable ON public.operacao_eventos;
CREATE TRIGGER trg_operacao_eventos_immutable
    BEFORE UPDATE OR DELETE ON public.operacao_eventos
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_operacao_eventos_mutation();

-- 4. Comentarios de documentacao
COMMENT ON TABLE public.autorizacoes IS 'Autorizacoes (opt-in) dos beneficiarios registradas junto a Central de Convenios.';
COMMENT ON TABLE public.operacoes_portabilidade IS 'Operacoes de portabilidade de convenios com idempotencia forte (UNIQUE idempotency_key) e maquina de estados.';
COMMENT ON TABLE public.operacao_parcelas IS 'Parcelas vinculadas a cada operacao de portabilidade e status de atualizacao da conta de recebimento.';
COMMENT ON TABLE public.operacao_eventos IS 'Trilha de auditoria imutavel (append-only) protegida por trigger contra UPDATE/DELETE.';

-- 5. Seguranca Supabase (RLS habilitado, acesso exclusivo do backend via JDBC)
ALTER TABLE public.autorizacoes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.operacoes_portabilidade ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.operacao_parcelas ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.operacao_eventos ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.autorizacoes, public.operacoes_portabilidade, public.operacao_parcelas, public.operacao_eventos FROM anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.prevent_operacao_eventos_mutation() FROM anon, authenticated;
