import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Activity,
  AlertCircle,
  ArrowRightLeft,
  Building2,
  Calendar,
  CheckCircle2,
  CopyCheck,
  KeyRound,
  Lock,
  RefreshCw,
  Send,
  UserCheck,
  UserPlus,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { api, ApiError } from '../lib/api';
import { formatCurrency, formatDate, generateUuid } from '../lib/format';
import type { BeneficiarioResumo, CriarOperacaoPayload, Operacao } from '../types/api';
import { NovoBeneficiarioModal } from './NovoBeneficiarioModal';
import { ParcelaStatusBadge } from './StatusBadge';

interface Props {
  onOpenAudit: (op: Operacao) => void;
}

export function PortabilidadeFlow({ onOpenAudit }: Props) {
  const queryClient = useQueryClient();

  const [selectedBeneficiario, setSelectedBeneficiario] = useState<BeneficiarioResumo | null>(null);
  const [selectedParcelas, setSelectedParcelas] = useState<string[]>([]);
  const [banco, setBanco] = useState('341');
  const [agencia, setAgencia] = useState('0001');
  const [conta, setConta] = useState('458920-7');
  const [idempotencyKey, setIdempotencyKey] = useState<string>(() => generateUuid());
  const [lastSubmitted, setLastSubmitted] = useState<{
    key: string;
    payload: CriarOperacaoPayload;
  } | null>(null);
  const [lastResult, setLastResult] = useState<{
    operacao: Operacao;
    idempotentReplay: boolean;
    replayCount: number;
  } | null>(null);
  const [novoModalOpen, setNovoModalOpen] = useState(false);
  const [banner, setBanner] = useState<{ type: 'success' | 'info' | 'error'; text: string } | null>(
    null
  );

  const {
    data: beneficiarios,
    isLoading: loadingBen,
    isError: errorBen,
    refetch: refetchBen,
  } = useQuery({
    queryKey: ['beneficiarios'],
    queryFn: api.listarBeneficiarios,
  });

  const activeBeneficiario = useMemo(() => {
    if (!selectedBeneficiario || !beneficiarios) return null;
    return (
      beneficiarios.find((b) => b.beneficiarioId === selectedBeneficiario.beneficiarioId) ??
      selectedBeneficiario
    );
  }, [selectedBeneficiario, beneficiarios]);

  const {
    data: agenda,
    isLoading: loadingAgenda,
    error: agendaError,
    refetch: refetchAgenda,
  } = useQuery({
    queryKey: ['agenda', activeBeneficiario?.beneficiarioId],
    queryFn: () => api.consultarAgenda(activeBeneficiario!.beneficiarioId),
    enabled: !!activeBeneficiario && activeBeneficiario.autorizado,
  });

  const optInMutation = useMutation({
    mutationFn: ({ beneficiarioId, convenioId }: { beneficiarioId: string; convenioId: string }) =>
      api.registrarAutorizacao(beneficiarioId, convenioId),
    onSuccess: (aut) => {
      queryClient.invalidateQueries({ queryKey: ['beneficiarios'] });
      queryClient.invalidateQueries({ queryKey: ['agenda', aut.beneficiarioId] });
      setBanner({
        type: 'success',
        text: `Autorização (opt-in) registrada com sucesso! Identificador único na Central: ${aut.centralAutorizacaoId}`,
      });
    },
    onError: (err) => {
      const msg = err instanceof ApiError ? `[${err.codigo}] ${err.message}` : String(err);
      setBanner({ type: 'error', text: msg });
    },
  });

  const criarOperacaoMutation = useMutation({
    mutationFn: ({ key, payload }: { key: string; payload: CriarOperacaoPayload }) =>
      api.criarOperacao(payload, key),
    onSuccess: (res, variables) => {
      queryClient.invalidateQueries({ queryKey: ['operacoes'] });
      queryClient.invalidateQueries({ queryKey: ['agenda', activeBeneficiario?.beneficiarioId] });
      setLastSubmitted({ key: variables.key, payload: variables.payload });
      setLastResult((prev) => ({
        operacao: res.operacao,
        idempotentReplay: res.idempotentReplay,
        replayCount:
          res.idempotentReplay && prev?.operacao.id === res.operacao.id
            ? prev.replayCount + 1
            : res.idempotentReplay
              ? 1
              : 0,
      }));

      if (res.idempotentReplay) {
        setBanner({
          type: 'info',
          text: `HTTP 200 OK · X-Idempotent-Replay: true — Reenvio com a mesma chave (${res.operacao.idempotencyKey.slice(
            0,
            8
          )}...) retornou a operação existente sem duplicar (Protocolo: ${
            res.operacao.protocoloCentral ?? 'N/A'
          }).`,
        });
      } else if (res.operacao.status === 'FALHA_INTEGRACAO') {
        setBanner({
          type: 'error',
          text: `Operação registrada na trilha, mas houve falha de integração com a Central: ${res.operacao.erroIntegracao}`,
        });
        setIdempotencyKey(generateUuid());
      } else if (res.operacao.status === 'REJEITADA') {
        setBanner({
          type: 'error',
          text: `Operação rejeitada pela Central: ${res.operacao.motivoRejeicao}`,
        });
        setIdempotencyKey(generateUuid());
      } else {
        setBanner({
          type: 'success',
          text: `HTTP 202 Accepted · X-Idempotent-Replay: false — Protocolo ${res.operacao.protocoloCentral} criado! Worker acompanhando confirmação via Redis Streams.`,
        });
        setSelectedParcelas([]);
        setIdempotencyKey(generateUuid());
      }
    },
    onError: (err) => {
      const msg = err instanceof ApiError ? `[${err.codigo}] ${err.message}` : String(err);
      setBanner({ type: 'error', text: msg });
    },
  });

  const toggleParcela = (parcelaId: string) => {
    setSelectedParcelas((prev) =>
      prev.includes(parcelaId) ? prev.filter((id) => id !== parcelaId) : [...prev, parcelaId]
    );
  };

  const totalSelecionado = useMemo(() => {
    if (!agenda) return 0;
    return agenda
      .filter((p) => selectedParcelas.includes(p.parcelaId))
      .reduce((acc, p) => acc + p.valor, 0);
  }, [agenda, selectedParcelas]);

  return (
    <div className="space-y-6">
      {banner && (
        <div
          className={`flex items-start gap-2.5 rounded-xl border px-4 py-3 text-sm ${
            banner.type === 'success'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
              : banner.type === 'info'
                ? 'border-indigo-200 bg-indigo-50 text-indigo-900'
                : 'border-rose-200 bg-rose-50 text-rose-900'
          }`}
        >
          {banner.type === 'error' ? (
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
          ) : (
            <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" />
          )}
          <span className="flex-1">{banner.text}</span>
          <button
            onClick={() => setBanner(null)}
            className="text-xs font-semibold opacity-70 hover:opacity-100"
          >
            Fechar
          </button>
        </div>
      )}

      {/* Passo 1: Beneficiarios & Opt-in */}
      <section className="rounded-2xl border border-slate-200 bg-white p-6 shadow-xs">
        <div className="flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <span className="flex h-7 w-7 items-center justify-center rounded-full bg-indigo-600 text-xs font-bold text-white">
              1
            </span>
            <div>
              <h2 className="text-base font-bold text-slate-900">
                Autorização (Opt-in) de Beneficiários
              </h2>
              <p className="text-xs text-slate-500">
                Capture o opt-in do beneficiário junto à Central para liberar a consulta da agenda de descontos futuros
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setNovoModalOpen(true)}
              className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700"
            >
              <UserPlus className="h-3.5 w-3.5" />
              Novo Beneficiário
            </button>
            <button
              onClick={() => refetchBen()}
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50"
            >
              <RefreshCw className="h-3.5 w-3.5" />
              Atualizar
            </button>
          </div>
        </div>

        {loadingBen ? (
          <div className="py-8 text-center text-sm text-slate-500">Carregando beneficiários...</div>
        ) : errorBen ? (
          <div className="mt-4 rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700">
            Erro ao consultar beneficiários. Verifique se backend (:8080) e central-mock (:8081) estão rodando.
          </div>
        ) : (
          <div className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            {beneficiarios?.map((ben) => {
              const isSelected = activeBeneficiario?.beneficiarioId === ben.beneficiarioId;
              return (
                <div
                  key={ben.beneficiarioId}
                  onClick={() => {
                    setSelectedBeneficiario(ben);
                    setSelectedParcelas([]);
                    setLastSubmitted(null);
                    setLastResult(null);
                  }}
                  className={`cursor-pointer rounded-xl border p-4 transition ${
                    isSelected
                      ? 'border-indigo-600 bg-indigo-50/40 ring-2 ring-indigo-100'
                      : 'border-slate-200 bg-white hover:border-slate-300'
                  }`}
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <span className="font-mono text-[11px] font-semibold text-indigo-700">
                        {ben.beneficiarioId}
                      </span>
                      <h3 className="text-sm font-bold text-slate-900">{ben.nome}</h3>
                    </div>
                    {ben.autorizado ? (
                      <span className="inline-flex items-center gap-1 rounded-full bg-emerald-100 px-2 py-0.5 text-[10px] font-bold text-emerald-800">
                        <UserCheck className="h-3 w-3" /> Opt-in
                      </span>
                    ) : (
                      <span className="inline-flex items-center gap-1 rounded-full bg-slate-100 px-2 py-0.5 text-[10px] font-semibold text-slate-600">
                        <Lock className="h-3 w-3" /> Pendente
                      </span>
                    )}
                  </div>
                  <p className="mt-1 text-xs text-slate-500">{ben.orgaoPagador}</p>
                  <p className="mt-0.5 font-mono text-[11px] text-slate-400">
                    {ben.convenioId} · {ben.cpfMascarado}
                  </p>

                  {ben.autorizado ? (
                    <div className="mt-3 rounded-lg bg-emerald-50/80 px-2.5 py-1.5 font-mono text-[10px] text-emerald-800">
                      ID: {ben.centralAutorizacaoId}
                    </div>
                  ) : (
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        setSelectedBeneficiario(ben);
                        optInMutation.mutate({
                          beneficiarioId: ben.beneficiarioId,
                          convenioId: ben.convenioId,
                        });
                      }}
                      disabled={optInMutation.isPending}
                      className="mt-3 w-full rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:opacity-50"
                    >
                      Registrar Opt-in
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </section>

      {/* Passo 2 + 3: Agenda e Portabilidade */}
      {activeBeneficiario && (
        <div className="grid gap-6 lg:grid-cols-3">
          {/* Passo 2: Agenda */}
          <section className="rounded-2xl border border-slate-200 bg-white p-6 shadow-xs lg:col-span-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2.5">
                <span className="flex h-7 w-7 items-center justify-center rounded-full bg-indigo-600 text-xs font-bold text-white">
                  2
                </span>
                <div>
                  <h2 className="text-base font-bold text-slate-900">
                    Agenda de Descontos Futuros — {activeBeneficiario.nome}
                  </h2>
                  <p className="text-xs text-slate-500">
                    Selecione uma ou mais parcelas elegíveis (status ABERTA) para solicitar portabilidade
                  </p>
                </div>
              </div>
              {activeBeneficiario.autorizado && (
                <button
                  onClick={() => refetchAgenda()}
                  className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1 text-xs font-medium text-slate-600 hover:bg-slate-50"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  Atualizar Agenda
                </button>
              )}
            </div>

            {!activeBeneficiario.autorizado ? (
              <div className="mt-5 flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-300 bg-slate-50 px-6 py-10 text-center">
                <Lock className="h-8 w-8 text-slate-400" />
                <p className="mt-2 text-sm font-semibold text-slate-700">
                  Beneficiário ainda não possui autorização (opt-in) ativa
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Registre a autorização para liberar a consulta da agenda de descontos junto à Central.
                </p>
                <button
                  onClick={() =>
                    optInMutation.mutate({
                      beneficiarioId: activeBeneficiario.beneficiarioId,
                      convenioId: activeBeneficiario.convenioId,
                    })
                  }
                  disabled={optInMutation.isPending}
                  className="mt-4 rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white hover:bg-indigo-700"
                >
                  Registrar Opt-in Agora
                </button>
              </div>
            ) : loadingAgenda ? (
              <div className="py-10 text-center text-sm text-slate-500">
                Consultando agenda na Central de Convênios...
              </div>
            ) : agendaError ? (
              <div className="mt-4 rounded-xl border border-rose-200 bg-rose-50 p-4 text-xs text-rose-700">
                Falha ao consultar agenda: {(agendaError as Error).message}
              </div>
            ) : (
              <div className="mt-4 overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead>
                    <tr className="border-b border-slate-200 text-[11px] uppercase tracking-wide text-slate-500">
                      <th className="py-2.5 pr-2">Sel.</th>
                      <th className="py-2.5 pr-3">Parcela</th>
                      <th className="py-2.5 pr-3">Convênio Origem</th>
                      <th className="py-2.5 pr-3">Data Desconto</th>
                      <th className="py-2.5 pr-3">Valor</th>
                      <th className="py-2.5 pr-3">Conta Atual</th>
                      <th className="py-2.5">Status</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {agenda?.map((p) => {
                      const checked = selectedParcelas.includes(p.parcelaId);
                      return (
                        <tr
                          key={p.parcelaId}
                          onClick={() => p.elegivel && toggleParcela(p.parcelaId)}
                          className={`${
                            p.elegivel
                              ? 'cursor-pointer hover:bg-indigo-50/40'
                              : 'bg-slate-50/60 opacity-65'
                          } ${checked ? 'bg-indigo-50/70' : ''}`}
                        >
                          <td className="py-3 pr-2">
                            <input
                              type="checkbox"
                              disabled={!p.elegivel}
                              checked={checked}
                              onChange={() => toggleParcela(p.parcelaId)}
                              onClick={(e) => e.stopPropagation()}
                              className="h-4 w-4 rounded border-slate-300 text-indigo-600 disabled:cursor-not-allowed"
                            />
                          </td>
                          <td className="py-3 pr-3 font-mono font-semibold text-slate-900">
                            {p.parcelaId}
                          </td>
                          <td className="py-3 pr-3">
                            <div className="font-medium text-slate-700">{p.convenioId}</div>
                            <div className="text-[10px] text-slate-400">{p.credorAtual}</div>
                          </td>
                          <td className="py-3 pr-3 text-slate-700">
                            <span className="inline-flex items-center gap-1">
                              <Calendar className="h-3.5 w-3.5 text-slate-400" />
                              {formatDate(p.dataDesconto)}
                            </span>
                          </td>
                          <td className="py-3 pr-3 font-semibold text-slate-900">
                            {formatCurrency(p.valor)}
                          </td>
                          <td className="py-3 pr-3 font-mono text-[11px] text-slate-600">
                            {p.contaRecebimento
                              ? `${p.contaRecebimento.banco} / ${p.contaRecebimento.agencia} / ${p.contaRecebimento.conta}`
                              : '-'}
                          </td>
                          <td className="py-3">
                            <ParcelaStatusBadge status={p.status} />
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          {/* Passo 3: Conta de Recebimento & Envio Idempotente */}
          <section className="rounded-2xl border border-slate-200 bg-white p-6 shadow-xs">
            <div className="flex items-center gap-2.5">
              <span className="flex h-7 w-7 items-center justify-center rounded-full bg-indigo-600 text-xs font-bold text-white">
                3
              </span>
              <div>
                <h2 className="text-base font-bold text-slate-900">Solicitar Portabilidade</h2>
                <p className="text-xs text-slate-500">Conta de recebimento de destino</p>
              </div>
            </div>

            <div className="mt-4 rounded-xl border border-indigo-100 bg-indigo-50/60 p-3.5">
              <div className="flex items-center justify-between text-xs text-indigo-800">
                <span className="inline-flex items-center gap-1 font-medium">
                  <ArrowRightLeft className="h-3.5 w-3.5" /> Parcelas selecionadas
                </span>
                <span className="font-bold">{selectedParcelas.length}</span>
              </div>
              <div className="mt-1 flex items-center justify-between text-sm font-bold text-indigo-950">
                <span>Valor Total</span>
                <span>{formatCurrency(totalSelecionado)}</span>
              </div>
            </div>

            <form
              className="mt-4 space-y-3"
              onSubmit={(e) => {
                e.preventDefault();
                criarOperacaoMutation.mutate({
                  key: idempotencyKey,
                  payload: {
                    beneficiarioId: activeBeneficiario!.beneficiarioId,
                    parcelas: selectedParcelas,
                    contaRecebimento: {
                      banco: banco.trim(),
                      agencia: agencia.trim(),
                      conta: conta.trim(),
                    },
                  },
                });
              }}
            >
              <div>
                <label className="block text-xs font-semibold text-slate-700">
                  <span className="inline-flex items-center gap-1">
                    <Building2 className="h-3.5 w-3.5 text-slate-400" /> Banco (COMPE)
                  </span>
                </label>
                <input
                  type="text"
                  required
                  value={banco}
                  onChange={(e) => setBanco(e.target.value)}
                  placeholder="Ex: 341"
                  className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold text-slate-700">Agência</label>
                  <input
                    type="text"
                    required
                    value={agencia}
                    onChange={(e) => setAgencia(e.target.value)}
                    placeholder="0001"
                    className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-slate-700">Conta</label>
                  <input
                    type="text"
                    required
                    value={conta}
                    onChange={(e) => setConta(e.target.value)}
                    placeholder="458920-7"
                    className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none"
                  />
                </div>
              </div>

              <div className="rounded-lg bg-slate-50 p-2.5 text-[11px] text-slate-600">
                <div className="flex items-center justify-between font-semibold text-slate-700">
                  <span className="inline-flex items-center gap-1">
                    <KeyRound className="h-3.5 w-3.5 text-indigo-500" /> Idempotency-Key
                  </span>
                  <button
                    type="button"
                    onClick={() => setIdempotencyKey(generateUuid())}
                    className="text-[10px] text-indigo-600 hover:underline"
                  >
                    Gerar nova
                  </button>
                </div>
                <p className="mt-1 truncate font-mono text-[10px] text-slate-500">
                  {idempotencyKey}
                </p>
              </div>

              <button
                type="submit"
                disabled={
                  !activeBeneficiario.autorizado ||
                  selectedParcelas.length === 0 ||
                  criarOperacaoMutation.isPending
                }
                className="inline-flex w-full items-center justify-center gap-2 rounded-xl bg-indigo-600 px-4 py-2.5 text-sm font-semibold text-white shadow-xs transition hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
              >
                <Send className="h-4 w-4" />
                {criarOperacaoMutation.isPending
                  ? 'Assinando HMAC e enviando...'
                  : 'Registrar Operação de Portabilidade'}
              </button>

              {lastSubmitted && (
                <button
                  type="button"
                  disabled={criarOperacaoMutation.isPending}
                  onClick={() =>
                    criarOperacaoMutation.mutate({
                      key: lastSubmitted.key,
                      payload: lastSubmitted.payload,
                    })
                  }
                  className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl border border-indigo-200 bg-indigo-50 px-3 py-2 text-xs font-semibold text-indigo-800 hover:bg-indigo-100 disabled:opacity-50"
                >
                  <CopyCheck className="h-3.5 w-3.5" />
                  Testar Idempotência (Reenviar mesma chave)
                </button>
              )}

              {lastResult && (
                <div
                  className={`rounded-xl border p-3 text-xs ${
                    lastResult.idempotentReplay
                      ? 'border-indigo-300 bg-indigo-50 text-indigo-950'
                      : 'border-emerald-200 bg-emerald-50 text-emerald-950'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2 font-mono text-[11px] font-bold">
                    <span>
                      {lastResult.idempotentReplay
                        ? 'HTTP 200 OK · X-Idempotent-Replay: true'
                        : 'HTTP 202 Accepted · X-Idempotent-Replay: false'}
                    </span>
                    {lastResult.replayCount > 0 && (
                      <span className="rounded-full bg-indigo-600 px-2 py-0.5 text-[10px] text-white">
                        {lastResult.replayCount}x bloqueado
                      </span>
                    )}
                  </div>
                  <p className="mt-1 text-[11px] opacity-90">
                    Protocolo: <strong className="font-mono">{lastResult.operacao.protocoloCentral ?? 'N/A'}</strong> ·
                    ID: <span className="font-mono">{lastResult.operacao.id.slice(0, 8)}...</span>
                  </p>
                  <button
                    type="button"
                    onClick={() => onOpenAudit(lastResult.operacao)}
                    className="mt-2 inline-flex items-center gap-1 font-semibold underline hover:opacity-80"
                  >
                    <Activity className="h-3.5 w-3.5" />
                    Abrir Trilha de Auditoria desta operação
                  </button>
                </div>
              )}
            </form>
          </section>
        </div>
      )}
      <NovoBeneficiarioModal
        open={novoModalOpen}
        onClose={() => setNovoModalOpen(false)}
        onCreated={(created) => {
          setSelectedBeneficiario(created);
          setSelectedParcelas([]);
          setLastSubmitted(null);
          setLastResult(null);
          setBanner({
            type: 'success',
            text: `Beneficiário ${created.nome} (${created.beneficiarioId}) criado com agenda de parcelas futuras! Agora clique em "Registrar Opt-in" para consultar a agenda.`,
          });
        }}
      />
    </div>
  );
}
