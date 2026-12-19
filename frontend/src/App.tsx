import { useQuery } from '@tanstack/react-query';
import {
  ArrowRightLeft,
  ClipboardList,
  ShieldCheck,
  Sliders,
} from 'lucide-react';
import { useState } from 'react';
import { AuditTimelineDrawer } from './components/AuditTimelineDrawer';
import { OperacoesPanel } from './components/OperacoesPanel';
import { PortabilidadeFlow } from './components/PortabilidadeFlow';
import { SimulatorPanel } from './components/SimulatorPanel';
import { api } from './lib/api';
import type { Operacao } from './types/api';

type Tab = 'jornada' | 'operacoes' | 'simulador';

export default function App() {
  const [activeTab, setActiveTab] = useState<Tab>('jornada');
  const [auditOperacaoId, setAuditOperacaoId] = useState<string | null>(null);

  const { data: operacoes } = useQuery({
    queryKey: ['operacoes'],
    queryFn: api.listarOperacoes,
    refetchInterval: 3000,
  });

  const { data: simConfig } = useQuery({
    queryKey: ['simulator-config'],
    queryFn: api.getSimulatorConfig,
    retry: false,
  });

  const selectedAuditOperacao: Operacao | null =
    operacoes?.find((o) => o.id === auditOperacaoId) ?? null;

  const pendentesCount =
    operacoes?.filter(
      (o) => o.status === 'PENDENTE_CONFIRMACAO' || o.status === 'SOLICITADA'
    ).length ?? 0;

  return (
    <div className="min-h-screen bg-slate-50">
      {/* Top Navbar */}
      <header className="sticky top-0 z-30 border-b border-slate-200 bg-white/95 backdrop-blur">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4 px-4 py-3.5 sm:px-6">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-indigo-600 text-white shadow-xs">
              <ShieldCheck className="h-6 w-6" />
            </div>
            <div>
              <h1 className="text-base font-bold tracking-tight text-slate-900">
                Portabilidade de Convênios
              </h1>
              <p className="text-xs text-slate-500">
                Plataforma da Nova Credora · HMAC-SHA256 · Idempotência · Redis Streams
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            {simConfig && (
              <button
                onClick={() => setActiveTab('simulador')}
                className={`hidden items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-semibold sm:inline-flex ${
                  simConfig.mode === 'NORMAL_CONFIRM'
                    ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
                    : 'border-amber-200 bg-amber-50 text-amber-800'
                }`}
              >
                <Sliders className="h-3.5 w-3.5" />
                Central: {simConfig.mode}
              </button>
            )}
          </div>
        </div>

        {/* Navigation Tabs */}
        <div className="mx-auto max-w-7xl px-4 sm:px-6">
          <nav className="flex gap-1 overflow-x-auto">
            <button
              onClick={() => setActiveTab('jornada')}
              className={`inline-flex items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-semibold transition ${
                activeTab === 'jornada'
                  ? 'border-indigo-600 text-indigo-700'
                  : 'border-transparent text-slate-500 hover:text-slate-800'
              }`}
            >
              <ArrowRightLeft className="h-4 w-4" />
              Nova Portabilidade
            </button>

            <button
              onClick={() => setActiveTab('operacoes')}
              className={`inline-flex items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-semibold transition ${
                activeTab === 'operacoes'
                  ? 'border-indigo-600 text-indigo-700'
                  : 'border-transparent text-slate-500 hover:text-slate-800'
              }`}
            >
              <ClipboardList className="h-4 w-4" />
              Operações & Auditoria
              {pendentesCount > 0 && (
                <span className="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-bold text-amber-800">
                  {pendentesCount}
                </span>
              )}
            </button>

            <button
              onClick={() => setActiveTab('simulador')}
              className={`inline-flex items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-semibold transition ${
                activeTab === 'simulador'
                  ? 'border-indigo-600 text-indigo-700'
                  : 'border-transparent text-slate-500 hover:text-slate-800'
              }`}
            >
              <Sliders className="h-4 w-4" />
              Simulador da Central
            </button>
          </nav>
        </div>
      </header>

      {/* Main Content */}
      <main className="mx-auto max-w-7xl px-4 py-6 sm:px-6">
        {activeTab === 'jornada' && (
          <div className="space-y-8">
            <PortabilidadeFlow
              onOpenAudit={(op) => {
                setAuditOperacaoId(op.id);
              }}
            />
            <OperacoesPanel onSelectAudit={(op) => setAuditOperacaoId(op.id)} />
          </div>
        )}

        {activeTab === 'operacoes' && (
          <OperacoesPanel onSelectAudit={(op) => setAuditOperacaoId(op.id)} />
        )}

        {activeTab === 'simulador' && <SimulatorPanel />}
      </main>

      <AuditTimelineDrawer
        operacao={selectedAuditOperacao}
        onClose={() => setAuditOperacaoId(null)}
      />
    </div>
  );
}
