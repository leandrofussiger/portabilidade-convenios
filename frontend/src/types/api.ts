export type OperacaoStatus =
  | 'SOLICITADA'
  | 'PENDENTE_CONFIRMACAO'
  | 'CONFIRMADA'
  | 'REJEITADA'
  | 'FALHA_INTEGRACAO';

export type TipoEventoOperacao =
  | 'OPERACAO_SOLICITADA'
  | 'SUBMETIDA_CENTRAL'
  | 'POLL_PENDENTE'
  | 'POLL_ERRO_TRANSITORIO'
  | 'OPERACAO_CONFIRMADA'
  | 'CONTA_RECEBIMENTO_ATUALIZADA'
  | 'OPERACAO_REJEITADA'
  | 'FALHA_INTEGRACAO'
  | 'ENVIADA_DLQ'
  | 'RETENTATIVA_INICIADA';

export type OrigemEvento =
  | 'PLATAFORMA'
  | 'CENTRAL_CONVENIOS'
  | 'WORKER_ASSINCRONO'
  | 'RECONCILER';

export type SimulatorMode =
  | 'NORMAL_CONFIRM'
  | 'REJECT_ASYNC'
  | 'TIMEOUT_REGISTER'
  | 'UNAVAILABLE_503'
  | 'MALFORMED_RESPONSE'
  | 'TRANSIENT_POLL_ERROR_THEN_CONFIRM';

export interface ContaRecebimento {
  banco: string;
  agencia: string;
  conta: string;
}

export interface BeneficiarioResumo {
  beneficiarioId: string;
  nome: string;
  cpfMascarado: string;
  convenioId: string;
  orgaoPagador: string;
  autorizado: boolean;
  centralAutorizacaoId: string | null;
  autorizadoEm: string | null;
}

export interface Autorizacao {
  id: string;
  beneficiarioId: string;
  beneficiarioNome: string;
  convenioId: string;
  centralAutorizacaoId: string;
  status: string;
  criadoEm: string;
}

export interface ParcelaAgenda {
  parcelaId: string;
  convenioId: string;
  valor: number;
  dataDesconto: string;
  status: 'ABERTA' | 'EM_PORTABILIDADE' | 'PORTADA' | 'LIQUIDADA' | string;
  elegivel: boolean;
  credorAtual: string;
  contaRecebimento: ContaRecebimento | null;
}

export interface OperacaoParcela {
  parcelaId: string;
  convenioOrigemId: string;
  valor: number;
  dataDesconto: string;
  contaRecebimentoAtualizada: boolean;
  contaDestino: ContaRecebimento | null;
}

export interface Operacao {
  id: string;
  idempotencyKey: string;
  beneficiarioId: string;
  credorCessionario: string;
  protocoloCentral: string | null;
  status: OperacaoStatus;
  contaRecebimento: ContaRecebimento;
  contaAtualizadaEm: string | null;
  motivoRejeicao: string | null;
  erroIntegracao: string | null;
  pollAttempts: number;
  nextPollAt: string | null;
  valorTotal: number;
  criadoEm: string;
  atualizadoEm: string;
  parcelas: OperacaoParcela[];
}

export interface OperacaoEvento {
  id: string;
  operacaoId: string;
  tipoEvento: TipoEventoOperacao;
  statusAnterior: OperacaoStatus | null;
  statusNovo: OperacaoStatus;
  origem: OrigemEvento;
  httpStatus: number | null;
  detalhe: string;
  payloadResumo: string | null;
  ocorridoEm: string;
}

export interface SimulatorConfig {
  mode: SimulatorMode;
  confirmationDelayMs: number;
  retryAfterSeconds: number;
  rejectReason: string;
}

export interface CriarOperacaoPayload {
  beneficiarioId: string;
  parcelas: string[];
  contaRecebimento: ContaRecebimento;
}

export interface CriarOperacaoHttpResult {
  operacao: Operacao;
  idempotentReplay: boolean;
}

export interface CriarBeneficiarioPayload {
  nome: string;
  cpf: string;
  convenioId: string;
  orgaoPagador: string;
  credorAtual: string;
  contaOrigem: ContaRecebimento;
  quantidadeParcelas: number;
  valorParcela: number;
}

export interface CircuitBreakerStatus {
  name: string;
  state: 'CLOSED' | 'OPEN' | 'HALF_OPEN' | string;
  failureRate: number;
  bufferedCalls: number;
  failedCalls: number;
  notPermittedCalls: number;
}
