import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { RotateCcw, Save, ShieldAlert, ShieldCheck, Sliders, Zap } from 'lucide-react';
import { useEffect, useState } from 'react';
import { api } from '../lib/api';
import type { SimulatorConfig, SimulatorMode } from '../types/api';

const MODES: { value: SimulatorMode; label: string; description: string }[] = [
  {
    value: 'NORMAL_CONFIRM',
    label: 'Sucesso Assíncrono (202 → 204 Retry-After → CONFIRMADA)',
    description: 'Aceita o registro, retorna 204 enquanto processa e confirma atualizando a conta.',
  },
  {
    value: 'REJECT_ASYNC',
    label: 'Rejeição Assíncrona pela Central (REJEITADA)',
    description: 'Aceita com 202, mas devolve REJEITADA com motivo no polling de status.',
  },
  {
    value: 'TRANSIENT_POLL_ERROR_THEN_CONFIRM',
    label: 'Erro 503 Transitório no 1º Poll → Backoff → CONFIRMADA',
    description: 'Simula falha transitória na primeira consulta de status para testar retry/backoff.',
  },
  {
    value: 'UNAVAILABLE_503',
    label: 'Central Indisponível (HTTP 503)',
    description: 'Retorna 503 Service Unavailable ao registrar ou consultar status.',
  },
  {
    value: 'TIMEOUT_REGISTER',
    label: 'Timeout na Central (Delay > Read Timeout)',
    description: 'Retém a resposta além do timeout do backend para testar tratamento de timeout.',
  },
  {
    value: 'MALFORMED_RESPONSE',
    label: 'Resposta Malformada / Inesperada',
    description: 'Retorna JSON truncado/inválido para testar proteção contra payload inesperado.',
  },
];

export function SimulatorPanel() {
  const queryClient = useQueryClient();
  const [feedback, setFeedback] = useState<string | null>(null);

  const { data: config, isLoading, isError } = useQuery({
    queryKey: ['simulator-config'],
    queryFn: api.getSimulatorConfig,
  });

  const { data: cbStatus } = useQuery({
    queryKey: ['circuit-breaker-status'],
    queryFn: api.getCircuitBreakerStatus,
    refetchInterval: 2000,
  });

  const resetCbMutation = useMutation({
    mutationFn: api.resetCircuitBreaker,
    onSuccess: (updated) => {
      queryClient.setQueryData(['circuit-breaker-status'], updated);
      setFeedback('Circuit Breaker resetado manualmente para CLOSED.');
      setTimeout(() => setFeedback(null), 3000);
    },
  });

  const [form, setForm] = useState<SimulatorConfig>({
    mode: 'NORMAL_CONFIRM',
    confirmationDelayMs: 4000,
    retryAfterSeconds: 2,
    rejectReason: 'Parcela bloqueada por averbacao judicial no convenio de origem',
  });

  useEffect(() => {
    if (config) {
      setForm(config);
    }
  }, [config]);

  const updateMutation = useMutation({
    mutationFn: api.updateSimulatorConfig,
    onSuccess: (updated) => {
      queryClient.setQueryData(['simulator-config'], updated);
      setFeedback('Cenário da Central atualizado com sucesso.');
      setTimeout(() => setFeedback(null), 3000);
    },
  });

  const resetMutation = useMutation({
    mutationFn: api.resetSimulator,
    onSuccess: (updated) => {
      queryClient.setQueryData(['simulator-config'], updated);
      queryClient.invalidateQueries({ queryKey: ['beneficiarios'] });
      queryClient.invalidateQueries({ queryKey: ['agenda'] });
      setFeedback('Central de Convênios resetada para o estado inicial (seed).');
      setTimeout(() => setFeedback(null), 4000);
    },
  });

  if (isLoading) {
    return (
      <div className="rounded-2xl border border-slate-200 bg-white p-6 text-sm text-slate-500">
        Carregando configuração do simulador da Central...
      </div>
    );
  }

  if (isError) {
    return (
      <div className="rounded-2xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-700">
        Não foi possível conectar ao simulador da Central de Convênios. Verifique se os serviços{' '}
        <code className="font-mono">backend</code> (:8080) e <code className="font-mono">central-mock</code> (:8081) estão em execução.
      </div>
    );
  }

  return (
    <div className="rounded-2xl border border-slate-200 bg-white p-6 shadow-xs">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-100 pb-4">
        <div className="flex items-center gap-2.5">
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-amber-100 text-amber-700">
            <Sliders className="h-5 w-5" />
          </div>
          <div>
            <h2 className="text-base font-bold text-slate-900">
              Controle de Cenários — Central de Convênios (Mock :8081)
            </h2>
            <p className="text-xs text-slate-500">
              Alterne o comportamento da Central em tempo real para demonstrar sucesso, rejeição, backoff e falhas de integração
            </p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => resetMutation.mutate()}
          disabled={resetMutation.isPending}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-50"
        >
          <RotateCcw className="h-3.5 w-3.5" />
          Resetar Seed da Central
        </button>
      </div>

      {feedback && (
        <div className="mt-4 flex items-center gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3.5 py-2 text-xs font-medium text-emerald-800">
          <Zap className="h-4 w-4" />
          {feedback}
        </div>
      )}

      {cbStatus && (
        <div
          className={`mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border p-4 ${
            cbStatus.state === 'OPEN'
              ? 'border-rose-300 bg-rose-50'
              : cbStatus.state === 'HALF_OPEN'
                ? 'border-amber-300 bg-amber-50'
                : 'border-emerald-200 bg-emerald-50/50'
          }`}
        >
          <div className="flex items-start gap-3">
            {cbStatus.state === 'OPEN' ? (
              <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-rose-600" />
            ) : (
              <ShieldCheck className="mt-0.5 h-5 w-5 shrink-0 text-emerald-600" />
            )}
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-xs font-bold text-slate-900">
                  Circuit Breaker (Resilience4j · {cbStatus.name})
                </span>
                <span
                  className={`rounded-full px-2 py-0.5 font-mono text-[11px] font-bold ${
                    cbStatus.state === 'OPEN'
                      ? 'bg-rose-600 text-white'
                      : cbStatus.state === 'HALF_OPEN'
                        ? 'bg-amber-500 text-white'
                        : 'bg-emerald-600 text-white'
                  }`}
                >
                  {cbStatus.state}
                </span>
              </div>
              <p className="mt-1 text-[11px] text-slate-600">
                Chamadas na janela: <strong>{cbStatus.bufferedCalls}</strong> · Falhas técnicas:{' '}
                <strong>{cbStatus.failedCalls}</strong> · Bloqueadas (fail-fast):{' '}
                <strong>{cbStatus.notPermittedCalls}</strong> · Taxa:{' '}
                <strong>{cbStatus.failureRate < 0 ? '0%' : `${cbStatus.failureRate.toFixed(0)}%`}</strong>
              </p>
              <p className="mt-0.5 text-[11px] text-slate-500">
                Para testar: ative <strong>UNAVAILABLE_503</strong> ou <strong>TIMEOUT_REGISTER</strong> e dispare 2 operações → o disjuntor abre (OPEN por 15s) e bloqueia a 3ª chamada com <code>CIRCUIT_BREAKER_ABERTO</code>.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => resetCbMutation.mutate()}
            disabled={resetCbMutation.isPending}
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-50"
          >
            <RotateCcw className="h-3.5 w-3.5" />
            Resetar Disjuntor
          </button>
        </div>
      )}

      <div className="mt-5 grid gap-5 lg:grid-cols-2">
        <div className="space-y-2">
          <label className="block text-xs font-semibold uppercase tracking-wide text-slate-500">
            Cenário de Resposta da Central
          </label>
          <div className="space-y-2">
            {MODES.map((m) => (
              <label
                key={m.value}
                className={`flex cursor-pointer items-start gap-3 rounded-xl border p-3 transition ${
                  form.mode === m.value
                    ? 'border-indigo-500 bg-indigo-50/50'
                    : 'border-slate-200 hover:border-slate-300'
                }`}
              >
                <input
                  type="radio"
                  name="simulatorMode"
                  value={m.value}
                  checked={form.mode === m.value}
                  onChange={() => setForm((prev) => ({ ...prev, mode: m.value }))}
                  className="mt-0.5 h-4 w-4 text-indigo-600"
                />
                <div>
                  <div className="text-xs font-semibold text-slate-900">{m.label}</div>
                  <div className="text-[11px] text-slate-500">{m.description}</div>
                </div>
              </label>
            ))}
          </div>
        </div>

        <div className="flex flex-col justify-between space-y-4">
          <div className="space-y-4 rounded-xl border border-slate-200 bg-slate-50 p-4">
            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Atraso de Confirmação Assíncrona (ms)
              </label>
              <input
                type="number"
                min={0}
                step={500}
                value={form.confirmationDelayMs}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    confirmationDelayMs: Number(e.target.value),
                  }))
                }
                className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
              />
              <p className="mt-1 text-[11px] text-slate-500">
                Tempo em que a Central responde <code>204 No Content</code> antes de confirmar ou rejeitar.
              </p>
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Header <code>Retry-After</code> (segundos)
              </label>
              <input
                type="number"
                min={1}
                max={30}
                value={form.retryAfterSeconds}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    retryAfterSeconds: Number(e.target.value),
                  }))
                }
                className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Motivo da Rejeição (para modo REJECT_ASYNC)
              </label>
              <input
                type="text"
                value={form.rejectReason}
                onChange={(e) =>
                  setForm((prev) => ({ ...prev, rejectReason: e.target.value }))
                }
                className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
              />
            </div>
          </div>

          <button
            type="button"
            onClick={() => updateMutation.mutate(form)}
            disabled={updateMutation.isPending}
            className="inline-flex w-full items-center justify-center gap-2 rounded-xl bg-indigo-600 px-4 py-2.5 text-sm font-semibold text-white shadow-xs hover:bg-indigo-700 disabled:opacity-50"
          >
            <Save className="h-4 w-4" />
            {updateMutation.isPending ? 'Aplicando cenário...' : 'Aplicar Cenário na Central'}
          </button>
        </div>
      </div>
    </div>
  );
}
