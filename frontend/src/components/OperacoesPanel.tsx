import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  Clock,
  Landmark,
  RefreshCw,
  RotateCw,
  XCircle,
} from 'lucide-react';
import { api } from '../lib/api';
import { formatCurrency, formatDateTime } from '../lib/format';
import type { Operacao } from '../types/api';
import { OperacaoStatusBadge } from './StatusBadge';

interface Props {
  onSelectAudit: (operacao: Operacao) => void;
}

export function OperacoesPanel({ onSelectAudit }: Props) {
  const queryClient = useQueryClient();

  const { data: operacoes, isLoading, isFetching, refetch } = useQuery({
    queryKey: ['operacoes'],
    queryFn: api.listarOperacoes,
    refetchInterval: (query) => {
      const list = query.state.data;
      const hasPending = list?.some(
        (op) => op.status === 'PENDENTE_CONFIRMACAO' || op.status === 'SOLICITADA'
      );
      return hasPending ? 1500 : 8000;
    },
  });

  const retryMutation = useMutation({
    mutationFn: api.retentarOperacao,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['operacoes'] });
      queryClient.invalidateQueries({ queryKey: ['agenda'] });
    },
  });

  const kpis = {
    total: operacoes?.length ?? 0,
    pendentes:
      operacoes?.filter(
        (o) => o.status === 'PENDENTE_CONFIRMACAO' || o.status === 'SOLICITADA'
      ).length ?? 0,
    confirmadas: operacoes?.filter((o) => o.status === 'CONFIRMADA').length ?? 0,
    falhasOuRejeitadas:
      operacoes?.filter((o) => o.status === 'REJEITADA' || o.status === 'FALHA_INTEGRACAO')
        .length ?? 0,
  };

  return (
    <div className="space-y-5">
      {/* KPI cards */}
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs">
          <div className="text-xs font-medium text-slate-500">Total de Operações</div>
          <div className="mt-1 text-2xl font-bold text-slate-900">{kpis.total}</div>
        </div>
        <div className="rounded-2xl border border-amber-200 bg-amber-50/40 p-4 shadow-xs">
          <div className="flex items-center gap-1.5 text-xs font-medium text-amber-800">
            <Clock className="h-3.5 w-3.5" /> Pendentes (Polling Assíncrono)
          </div>
          <div className="mt-1 text-2xl font-bold text-amber-900">{kpis.pendentes}</div>
        </div>
        <div className="rounded-2xl border border-emerald-200 bg-emerald-50/40 p-4 shadow-xs">
          <div className="flex items-center gap-1.5 text-xs font-medium text-emerald-800">
            <CheckCircle2 className="h-3.5 w-3.5" /> Confirmadas (Conta Atualizada)
          </div>
          <div className="mt-1 text-2xl font-bold text-emerald-900">{kpis.confirmadas}</div>
        </div>
        <div className="rounded-2xl border border-rose-200 bg-rose-50/40 p-4 shadow-xs">
          <div className="flex items-center gap-1.5 text-xs font-medium text-rose-800">
            <AlertTriangle className="h-3.5 w-3.5" /> Rejeitadas / Falhas Integração
          </div>
          <div className="mt-1 text-2xl font-bold text-rose-900">{kpis.falhasOuRejeitadas}</div>
        </div>
      </div>

      {/* Operations list */}
      <section className="rounded-2xl border border-slate-200 bg-white p-6 shadow-xs">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-bold text-slate-900">
              Operações de Portabilidade & Acompanhamento Assíncrono
            </h2>
            <p className="text-xs text-slate-500">
              Atualização automática enquanto houver operações pendentes de confirmação na Central
            </p>
          </div>
          <button
            onClick={() => refetch()}
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${isFetching ? 'animate-spin' : ''}`} />
            Atualizar
          </button>
        </div>

        {isLoading ? (
          <div className="py-12 text-center text-sm text-slate-500">Carregando operações...</div>
        ) : !operacoes || operacoes.length === 0 ? (
          <div className="mt-4 rounded-xl border border-dashed border-slate-300 bg-slate-50 py-12 text-center text-sm text-slate-500">
            Nenhuma operação de portabilidade registrada ainda. Inicie uma operação na aba{' '}
            <strong>Nova Portabilidade</strong>.
          </div>
        ) : (
          <div className="mt-4 space-y-3">
            {operacoes.map((op) => (
              <div
                key={op.id}
                className="rounded-xl border border-slate-200 bg-white p-4 transition hover:border-slate-300"
              >
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <OperacaoStatusBadge status={op.status} />
                      <span className="font-mono text-xs font-bold text-slate-900">
                        {op.protocoloCentral ?? 'Sem protocolo'}
                      </span>
                      <span className="text-xs text-slate-500">
                        · Beneficiário <strong>{op.beneficiarioId}</strong>
                      </span>
                    </div>
                    <div className="mt-1.5 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-slate-600">
                      <span>
                        Valor Total: <strong className="text-slate-900">{formatCurrency(op.valorTotal)}</strong>
                      </span>
                      <span>
                        Parcelas: <strong className="font-mono">{op.parcelas.map((p) => p.parcelaId).join(', ')}</strong>
                      </span>
                      <span>Solicitada em: {formatDateTime(op.criadoEm)}</span>
                      {op.pollAttempts > 0 && (
                        <span>Consultas de status: {op.pollAttempts}</span>
                      )}
                    </div>
                  </div>

                  <div className="flex items-center gap-2">
                    {op.status === 'FALHA_INTEGRACAO' && (
                      <button
                        type="button"
                        onClick={() => retryMutation.mutate(op.id)}
                        disabled={retryMutation.isPending}
                        className="inline-flex items-center gap-1.5 rounded-lg bg-orange-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-orange-700 disabled:opacity-50"
                      >
                        <RotateCw className="h-3.5 w-3.5" />
                        Retentar Operação
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => onSelectAudit(op)}
                      className="inline-flex items-center gap-1.5 rounded-lg border border-indigo-200 bg-indigo-50 px-3 py-1.5 text-xs font-semibold text-indigo-800 hover:bg-indigo-100"
                    >
                      <Activity className="h-3.5 w-3.5" />
                      Trilha de Auditoria
                    </button>
                  </div>
                </div>

                {/* Receiving account status */}
                <div className="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-lg bg-slate-50 px-3 py-2 text-xs">
                  <div className="flex items-center gap-2 text-slate-700">
                    <Landmark className="h-4 w-4 text-slate-400" />
                    <span>
                      Conta Destino:{' '}
                      <strong className="font-mono">
                        Banco {op.contaRecebimento.banco} · Ag {op.contaRecebimento.agencia} · Cc{' '}
                        {op.contaRecebimento.conta}
                      </strong>
                    </span>
                  </div>
                  {op.contaAtualizadaEm ? (
                    <span className="inline-flex items-center gap-1 rounded-full bg-emerald-100 px-2.5 py-0.5 text-[11px] font-semibold text-emerald-800">
                      <CheckCircle2 className="h-3.5 w-3.5" />
                      Conta de Recebimento Atualizada ({formatDateTime(op.contaAtualizadaEm)})
                    </span>
                  ) : (
                    <span className="text-[11px] text-slate-400">
                      Aguardando confirmação para atualização da conta
                    </span>
                  )}
                </div>

                {/* Explicit rejection or integration error callout */}
                {op.motivoRejeicao && (
                  <div className="mt-3 flex items-start gap-2 rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-800">
                    <XCircle className="mt-0.5 h-4 w-4 shrink-0" />
                    <div>
                      <strong>Motivo da rejeição pela Central:</strong> {op.motivoRejeicao}
                    </div>
                  </div>
                )}

                {op.erroIntegracao && (
                  <div className="mt-3 flex items-start gap-2 rounded-lg border border-orange-200 bg-orange-50 px-3 py-2 text-xs text-orange-900">
                    <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
                    <div>
                      <strong>Erro de integração com a Central:</strong> {op.erroIntegracao}
                    </div>
                  </div>
                )}
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}
