import { useQuery } from '@tanstack/react-query';
import {
  Activity,
  ArrowRight,
  CheckCircle2,
  Clock,
  FileText,
  RefreshCw,
  ShieldCheck,
  X,
} from 'lucide-react';
import { api } from '../lib/api';
import { formatCurrency, formatDateTime } from '../lib/format';
import type { Operacao, TipoEventoOperacao } from '../types/api';
import { OperacaoStatusBadge } from './StatusBadge';

interface Props {
  operacao: Operacao | null;
  onClose: () => void;
}

const EVENT_COLORS: Record<TipoEventoOperacao, string> = {
  OPERACAO_SOLICITADA: 'bg-sky-500',
  SUBMETIDA_CENTRAL: 'bg-indigo-500',
  POLL_PENDENTE: 'bg-amber-400',
  POLL_ERRO_TRANSITORIO: 'bg-orange-400',
  OPERACAO_CONFIRMADA: 'bg-emerald-500',
  CONTA_RECEBIMENTO_ATUALIZADA: 'bg-teal-600',
  OPERACAO_REJEITADA: 'bg-rose-500',
  FALHA_INTEGRACAO: 'bg-red-600',
  ENVIADA_DLQ: 'bg-red-800',
  RETENTATIVA_INICIADA: 'bg-violet-500',
};

export function AuditTimelineDrawer({ operacao, onClose }: Props) {
  const { data: eventos, isLoading, isFetching, refetch } = useQuery({
    queryKey: ['operacao-eventos', operacao?.id],
    queryFn: () => api.listarEventos(operacao!.id),
    enabled: !!operacao,
    refetchInterval:
      operacao &&
      (operacao.status === 'PENDENTE_CONFIRMACAO' || operacao.status === 'SOLICITADA')
        ? 1500
        : false,
  });

  if (!operacao) return null;

  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-slate-900/40 backdrop-blur-xs">
      <div className="flex h-full w-full max-w-2xl flex-col bg-white shadow-2xl">
        {/* Header */}
        <div className="flex items-start justify-between border-b border-slate-200 px-6 py-4">
          <div>
            <div className="flex items-center gap-2">
              <Activity className="h-5 w-5 text-indigo-600" />
              <h2 className="text-lg font-bold text-slate-900">
                Trilha de Auditoria Imutável
              </h2>
            </div>
            <p className="mt-0.5 text-xs text-slate-500">
              Registro append-only de todas as transições de estado e retornos da Central
            </p>
          </div>
          <div className="flex items-center gap-2">
            <button
              onClick={() => refetch()}
              className="rounded-lg border border-slate-200 p-1.5 text-slate-500 hover:bg-slate-50 hover:text-slate-700"
              title="Atualizar trilha"
            >
              <RefreshCw className={`h-4 w-4 ${isFetching ? 'animate-spin' : ''}`} />
            </button>
            <button
              onClick={onClose}
              className="rounded-lg border border-slate-200 p-1.5 text-slate-500 hover:bg-slate-50 hover:text-slate-700"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        {/* Operation summary */}
        <div className="grid grid-cols-2 gap-3 border-b border-slate-200 bg-slate-50 px-6 py-4 text-xs sm:grid-cols-3">
          <div>
            <span className="text-slate-500">Status Atual</span>
            <div className="mt-1">
              <OperacaoStatusBadge status={operacao.status} />
            </div>
          </div>
          <div>
            <span className="text-slate-500">Protocolo Central</span>
            <p className="mt-1 font-mono font-semibold text-slate-800">
              {operacao.protocoloCentral ?? 'Não emitido'}
            </p>
          </div>
          <div>
            <span className="text-slate-500">Valor Total</span>
            <p className="mt-1 font-semibold text-slate-800">
              {formatCurrency(operacao.valorTotal)} ({operacao.parcelas.length} parcela(s))
            </p>
          </div>
          <div className="col-span-2 sm:col-span-3">
            <span className="text-slate-500">Idempotency-Key</span>
            <p className="mt-0.5 font-mono text-[11px] text-slate-700">
              {operacao.idempotencyKey}
            </p>
          </div>
          {operacao.contaAtualizadaEm && (
            <div className="col-span-2 flex items-center gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-emerald-800 sm:col-span-3">
              <CheckCircle2 className="h-4 w-4 shrink-0" />
              <span>
                Conta de recebimento atualizada para{' '}
                <strong>
                  Banco {operacao.contaRecebimento.banco} / Ag {operacao.contaRecebimento.agencia} / Cc{' '}
                  {operacao.contaRecebimento.conta}
                </strong>{' '}
                em {formatDateTime(operacao.contaAtualizadaEm)}
              </span>
            </div>
          )}
        </div>

        {/* Events list */}
        <div className="flex-1 overflow-y-auto px-6 py-5">
          {isLoading ? (
            <div className="flex items-center justify-center py-12 text-sm text-slate-500">
              Carregando eventos de auditoria...
            </div>
          ) : !eventos || eventos.length === 0 ? (
            <div className="py-12 text-center text-sm text-slate-500">
              Nenhum evento registrado para esta operação.
            </div>
          ) : (
            <ol className="relative border-l-2 border-slate-200 pl-6">
              {eventos.map((ev, idx) => (
                <li key={ev.id} className="mb-6 last:mb-0">
                  <span
                    className={`absolute -left-[9px] flex h-4 w-4 items-center justify-center rounded-full ring-4 ring-white ${
                      EVENT_COLORS[ev.tipoEvento] ?? 'bg-slate-400'
                    }`}
                  />
                  <div className="rounded-xl border border-slate-200 bg-white p-3.5 shadow-xs">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <span className="font-mono text-xs font-bold text-slate-900">
                          #{idx + 1} {ev.tipoEvento}
                        </span>
                        <span className="rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-medium text-slate-600">
                          {ev.origem}
                        </span>
                        {ev.httpStatus && (
                          <span className="rounded bg-indigo-50 px-1.5 py-0.5 font-mono text-[10px] font-semibold text-indigo-700">
                            HTTP {ev.httpStatus}
                          </span>
                        )}
                      </div>
                      <span className="inline-flex items-center gap-1 text-[11px] text-slate-500">
                        <Clock className="h-3 w-3" />
                        {formatDateTime(ev.ocorridoEm)}
                      </span>
                    </div>

                    <div className="mt-2 flex items-center gap-1.5 text-[11px] font-medium text-slate-600">
                      <ShieldCheck className="h-3.5 w-3.5 text-slate-400" />
                      <span>{ev.statusAnterior ?? 'INICIO'}</span>
                      <ArrowRight className="h-3 w-3 text-slate-400" />
                      <span className="font-semibold text-slate-900">{ev.statusNovo}</span>
                    </div>

                    <p className="mt-2 text-xs leading-relaxed text-slate-700">{ev.detalhe}</p>

                    {ev.payloadResumo && (
                      <div className="mt-2.5 rounded-lg bg-slate-900 p-2.5 font-mono text-[11px] text-slate-200">
                        <div className="mb-1 flex items-center gap-1 text-[10px] uppercase tracking-wide text-slate-400">
                          <FileText className="h-3 w-3" /> Retorno / Payload
                        </div>
                        <pre className="whitespace-pre-wrap break-all">{ev.payloadResumo}</pre>
                      </div>
                    )}
                  </div>
                </li>
              ))}
            </ol>
          )}
        </div>
      </div>
    </div>
  );
}
