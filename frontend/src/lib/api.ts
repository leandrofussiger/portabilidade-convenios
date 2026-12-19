import type {
  Autorizacao,
  BeneficiarioResumo,
  CircuitBreakerStatus,
  CriarBeneficiarioPayload,
  CriarOperacaoHttpResult,
  CriarOperacaoPayload,
  Operacao,
  OperacaoEvento,
  ParcelaAgenda,
  SimulatorConfig,
} from '../types/api';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '');

export class ApiError extends Error {
  codigo: string;
  httpStatus: number;

  constructor(codigo: string, mensagem: string, httpStatus: number) {
    super(mensagem);
    this.codigo = codigo;
    this.httpStatus = httpStatus;
  }
}

async function parseError(res: Response): Promise<ApiError> {
  try {
    const data = await res.json();
    return new ApiError(
      data.codigo || 'ERRO_API',
      data.mensagem || data.message || `Erro HTTP ${res.status}`,
      res.status
    );
  } catch {
    return new ApiError('ERRO_API', `Falha na requisicao (HTTP ${res.status})`, res.status);
  }
}

async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${BASE_URL}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers ?? {}),
    },
  });
  if (!res.ok) {
    throw await parseError(res);
  }
  return (await res.json()) as T;
}

export const api = {
  listarBeneficiarios: () => requestJson<BeneficiarioResumo[]>('/api/beneficiarios'),

  listarAutorizacoes: () => requestJson<Autorizacao[]>('/api/autorizacoes'),

  registrarAutorizacao: (beneficiarioId: string, convenioId: string) =>
    requestJson<Autorizacao>('/api/autorizacoes', {
      method: 'POST',
      body: JSON.stringify({ beneficiarioId, convenioId }),
    }),

  consultarAgenda: (beneficiarioId: string) =>
    requestJson<ParcelaAgenda[]>(`/api/beneficiarios/${encodeURIComponent(beneficiarioId)}/agenda`),

  listarOperacoes: () => requestJson<Operacao[]>('/api/operacoes'),

  listarEventos: (operacaoId: string) =>
    requestJson<OperacaoEvento[]>(`/api/operacoes/${encodeURIComponent(operacaoId)}/eventos`),

  criarOperacao: async (
    payload: CriarOperacaoPayload,
    idempotencyKey: string
  ): Promise<CriarOperacaoHttpResult> => {
    const res = await fetch(`${BASE_URL}/api/operacoes`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(payload),
    });
    if (!res.ok) {
      throw await parseError(res);
    }
    const operacao = (await res.json()) as Operacao;
    const idempotentReplay = res.headers.get('X-Idempotent-Replay') === 'true';
    return { operacao, idempotentReplay };
  },

  retentarOperacao: (operacaoId: string) =>
    requestJson<Operacao>(`/api/operacoes/${encodeURIComponent(operacaoId)}/retentar`, {
      method: 'POST',
    }),

  getSimulatorConfig: () => requestJson<SimulatorConfig>('/api/simulador/config'),

  updateSimulatorConfig: (config: SimulatorConfig) =>
    requestJson<SimulatorConfig>('/api/simulador/config', {
      method: 'PUT',
      body: JSON.stringify(config),
    }),

  resetSimulator: () =>
    requestJson<SimulatorConfig>('/api/simulador/reset', {
      method: 'POST',
    }),

  criarBeneficiario: (payload: CriarBeneficiarioPayload) =>
    requestJson<BeneficiarioResumo>('/api/simulador/beneficiarios', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  getCircuitBreakerStatus: () =>
    requestJson<CircuitBreakerStatus>('/api/simulador/circuit-breaker'),

  resetCircuitBreaker: () =>
    requestJson<CircuitBreakerStatus>('/api/simulador/circuit-breaker/reset', {
      method: 'POST',
    }),
};
