import {
  AlertTriangle,
  CheckCircle2,
  Clock,
  Loader2,
  XCircle,
} from 'lucide-react';
import type { OperacaoStatus } from '../types/api';

const OPERACAO_STYLES: Record<
  OperacaoStatus,
  { label: string; className: string; icon: typeof Clock }
> = {
  SOLICITADA: {
    label: 'Solicitada',
    className: 'bg-sky-50 text-sky-700 border-sky-200',
    icon: Clock,
  },
  PENDENTE_CONFIRMACAO: {
    label: 'Pendente na Central',
    className: 'bg-amber-50 text-amber-800 border-amber-200',
    icon: Loader2,
  },
  CONFIRMADA: {
    label: 'Confirmada',
    className: 'bg-emerald-50 text-emerald-800 border-emerald-200',
    icon: CheckCircle2,
  },
  REJEITADA: {
    label: 'Rejeitada',
    className: 'bg-rose-50 text-rose-800 border-rose-200',
    icon: XCircle,
  },
  FALHA_INTEGRACAO: {
    label: 'Falha de Integração',
    className: 'bg-orange-50 text-orange-800 border-orange-300',
    icon: AlertTriangle,
  },
};

export function OperacaoStatusBadge({ status }: { status: OperacaoStatus }) {
  const cfg = OPERACAO_STYLES[status];
  const Icon = cfg.icon;
  const spin = status === 'PENDENTE_CONFIRMACAO' ? 'animate-spin' : '';

  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${cfg.className}`}
    >
      <Icon className={`h-3.5 w-3.5 ${spin}`} />
      {cfg.label}
    </span>
  );
}

export function ParcelaStatusBadge({ status }: { status: string }) {
  const map: Record<string, string> = {
    ABERTA: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    EM_PORTABILIDADE: 'bg-amber-50 text-amber-700 border-amber-200',
    PORTADA: 'bg-indigo-50 text-indigo-700 border-indigo-200',
    LIQUIDADA: 'bg-slate-100 text-slate-600 border-slate-200',
  };
  const labels: Record<string, string> = {
    ABERTA: 'Aberta (Elegível)',
    EM_PORTABILIDADE: 'Em Portabilidade',
    PORTADA: 'Portada',
    LIQUIDADA: 'Liquidada',
  };
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2 py-0.5 text-xs font-medium ${
        map[status] ?? 'bg-slate-100 text-slate-700 border-slate-200'
      }`}
    >
      {labels[status] ?? status}
    </span>
  );
}
