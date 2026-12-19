-- Endurecimento especifico para PostgreSQL / Supabase:
-- 1. Trigger append-only impedindo UPDATE/DELETE na trilha de auditoria (operacao_eventos)
-- 2. Indice parcial otimizado para o Reconciler e consultas de operacoes pendentes
-- 3. Row-Level Security (RLS) ativado nas tabelas do schema public para bloquear acesso indevido via Data API (anon/authenticated)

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

-- Indice parcial de alta performance para busca de operacoes pendentes (Reconciler / polling)
CREATE INDEX IF NOT EXISTS idx_operacoes_pendentes_reconcile
    ON public.operacoes_portabilidade (atualizado_em, next_poll_at)
    WHERE status = 'PENDENTE_CONFIRMACAO';

-- Documentacao do schema no catalogo do PostgreSQL
COMMENT ON TABLE public.autorizacoes IS 'Autorizacoes (opt-in) dos beneficiarios registradas junto a Central de Convenios.';
COMMENT ON TABLE public.operacoes_portabilidade IS 'Operacoes de portabilidade de convenios com idempotencia forte (UNIQUE idempotency_key) e maquina de estados.';
COMMENT ON TABLE public.operacao_parcelas IS 'Parcelas vinculadas a cada operacao de portabilidade e status de atualizacao da conta de recebimento.';
COMMENT ON TABLE public.operacao_eventos IS 'Trilha de auditoria imutavel (append-only) protegida por trigger contra UPDATE/DELETE.';

-- Seguranca Supabase (Defense in Depth):
-- Como o acesso e exclusivo do backend Spring Boot via conexao JDBC privilegiada,
-- habilitamos RLS sem politicas permissivas para anon/authenticated e revogamos grants publicos.
ALTER TABLE public.autorizacoes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.operacoes_portabilidade ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.operacao_parcelas ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.operacao_eventos ENABLE ROW LEVEL SECURITY;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN
        REVOKE ALL ON TABLE public.autorizacoes, public.operacoes_portabilidade, public.operacao_parcelas, public.operacao_eventos FROM anon;
        REVOKE EXECUTE ON FUNCTION public.prevent_operacao_eventos_mutation() FROM anon;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN
        REVOKE ALL ON TABLE public.autorizacoes, public.operacoes_portabilidade, public.operacao_parcelas, public.operacao_eventos FROM authenticated;
        REVOKE EXECUTE ON FUNCTION public.prevent_operacao_eventos_mutation() FROM authenticated;
    END IF;
END;
$$;
