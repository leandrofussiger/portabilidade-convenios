import { useMutation, useQueryClient } from '@tanstack/react-query';
import { AlertCircle, Shuffle, UserPlus, X } from 'lucide-react';
import { useState } from 'react';
import { api, ApiError } from '../lib/api';
import { generateValidCpf } from '../lib/format';
import type { BeneficiarioResumo } from '../types/api';

interface Props {
  open: boolean;
  onClose: () => void;
  onCreated: (beneficiario: BeneficiarioResumo) => void;
}

const CONVENIOS_PRESET = [
  { id: 'CONV-INSS-01', orgao: 'INSS - Benefício Aposentadoria' },
  { id: 'CONV-SIAPE-02', orgao: 'SIAPE - Servidor Federal' },
  { id: 'CONV-ESTADUAL-03', orgao: 'Governo Estadual - Folha Ativa' },
  { id: 'CONV-MUNICIPAL-04', orgao: 'Prefeitura Municipal - Folha Ativa' },
];

export function NovoBeneficiarioModal({ open, onClose, onCreated }: Props) {
  const queryClient = useQueryClient();

  const [nome, setNome] = useState('');
  const [cpf, setCpf] = useState('');
  const [convenioId, setConvenioId] = useState('CONV-INSS-01');
  const [orgaoPagador, setOrgaoPagador] = useState('INSS - Benefício Aposentadoria');
  const [credorAtual, setCredorAtual] = useState('BANCO_ORIGEM_SA');
  const [bancoOrigem, setBancoOrigem] = useState('001');
  const [agenciaOrigem, setAgenciaOrigem] = useState('1234');
  const [contaOrigem, setContaOrigem] = useState('55441-0');
  const [quantidadeParcelas, setQuantidadeParcelas] = useState(4);
  const [valorParcela, setValorParcela] = useState('520.00');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const createMutation = useMutation({
    mutationFn: () =>
      api.criarBeneficiario({
        nome: nome.trim(),
        cpf: cpf.trim(),
        convenioId: convenioId.trim(),
        orgaoPagador: orgaoPagador.trim(),
        credorAtual: credorAtual.trim(),
        contaOrigem: {
          banco: bancoOrigem.trim(),
          agencia: agenciaOrigem.trim(),
          conta: contaOrigem.trim(),
        },
        quantidadeParcelas,
        valorParcela: Number(valorParcela),
      }),
    onSuccess: (created) => {
      queryClient.invalidateQueries({ queryKey: ['beneficiarios'] });
      setNome('');
      setCpf('');
      setErrorMsg(null);
      onCreated(created);
      onClose();
    },
    onError: (err) => {
      const msg = err instanceof ApiError ? `[${err.codigo}] ${err.message}` : String(err);
      setErrorMsg(msg);
    },
  });

  if (!open) return null;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4 backdrop-blur-xs">
      <div className="w-full max-w-lg rounded-2xl border border-slate-200 bg-white shadow-2xl">
        <div className="flex items-center justify-between border-b border-slate-200 px-6 py-4">
          <div className="flex items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-indigo-100 text-indigo-700">
              <UserPlus className="h-4 w-4" />
            </div>
            <div>
              <h3 className="text-base font-bold text-slate-900">
                Cadastrar Novo Beneficiário
              </h3>
              <p className="text-xs text-slate-500">
                Cria o beneficiário e gera sua agenda de parcelas futuras na Central de Convênios
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg border border-slate-200 p-1.5 text-slate-500 hover:bg-slate-50"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <form
          className="space-y-4 px-6 py-5"
          onSubmit={(e) => {
            e.preventDefault();
            setErrorMsg(null);
            createMutation.mutate();
          }}
        >
          {errorMsg && (
            <div className="flex items-start gap-2 rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-800">
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
              <span>{errorMsg}</span>
            </div>
          )}

          <div className="grid gap-3 sm:grid-cols-2">
            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold text-slate-700">
                Nome Completo
              </label>
              <input
                type="text"
                required
                value={nome}
                onChange={(e) => setNome(e.target.value)}
                placeholder="Ex: Fernanda Oliveira Santos"
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">CPF</label>
              <div className="mt-1 flex gap-1.5">
                <input
                  type="text"
                  required
                  value={cpf}
                  onChange={(e) => setCpf(e.target.value)}
                  placeholder="123.456.789-00"
                  className="w-full min-w-0 rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none"
                />
                <button
                  type="button"
                  onClick={() => setCpf(generateValidCpf())}
                  title="Gerar CPF aleatório válido"
                  className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-indigo-200 bg-indigo-50 px-2.5 py-2 text-xs font-semibold text-indigo-700 hover:bg-indigo-100"
                >
                  <Shuffle className="h-3.5 w-3.5" />
                  Gerar
                </button>
              </div>
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">Convênio</label>
              <select
                value={convenioId}
                onChange={(e) => {
                  const selected = CONVENIOS_PRESET.find((c) => c.id === e.target.value);
                  setConvenioId(e.target.value);
                  if (selected) setOrgaoPagador(selected.orgao);
                }}
                className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none"
              >
                {CONVENIOS_PRESET.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.id}
                  </option>
                ))}
              </select>
            </div>

            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold text-slate-700">
                Órgão Pagador
              </label>
              <input
                type="text"
                required
                value={orgaoPagador}
                onChange={(e) => setOrgaoPagador(e.target.value)}
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none"
              />
            </div>
          </div>

          <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
            <div className="text-[11px] font-bold uppercase tracking-wide text-slate-500">
              Agenda de Parcelas Futuras (Credor Atual)
            </div>
            <div className="mt-2.5 grid gap-3 sm:grid-cols-2">
              <div className="sm:col-span-2">
                <label className="block text-xs font-semibold text-slate-700">
                  Credor de Origem
                </label>
                <input
                  type="text"
                  required
                  value={credorAtual}
                  onChange={(e) => setCredorAtual(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm"
                />
              </div>

              <div>
                <label className="block text-xs font-semibold text-slate-700">
                  Qtd. Parcelas (1–24)
                </label>
                <input
                  type="number"
                  min={1}
                  max={24}
                  required
                  value={quantidadeParcelas}
                  onChange={(e) => setQuantidadeParcelas(Number(e.target.value))}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm"
                />
              </div>

              <div>
                <label className="block text-xs font-semibold text-slate-700">
                  Valor de Cada Parcela (R$)
                </label>
                <input
                  type="number"
                  min={1}
                  step="0.01"
                  required
                  value={valorParcela}
                  onChange={(e) => setValorParcela(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm"
                />
              </div>

              <div className="grid grid-cols-3 gap-2 sm:col-span-2">
                <div>
                  <label className="block text-[11px] font-semibold text-slate-600">
                    Banco Origem
                  </label>
                  <input
                    type="text"
                    required
                    value={bancoOrigem}
                    onChange={(e) => setBancoOrigem(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs"
                  />
                </div>
                <div>
                  <label className="block text-[11px] font-semibold text-slate-600">
                    Agência
                  </label>
                  <input
                    type="text"
                    required
                    value={agenciaOrigem}
                    onChange={(e) => setAgenciaOrigem(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs"
                  />
                </div>
                <div>
                  <label className="block text-[11px] font-semibold text-slate-600">
                    Conta
                  </label>
                  <input
                    type="text"
                    required
                    value={contaOrigem}
                    onChange={(e) => setContaOrigem(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs"
                  />
                </div>
              </div>
            </div>
          </div>

          <div className="flex items-center justify-end gap-2 pt-1">
            <button
              type="button"
              onClick={onClose}
              className="rounded-xl border border-slate-300 px-4 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50"
            >
              Cancelar
            </button>
            <button
              type="submit"
              disabled={createMutation.isPending}
              className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white hover:bg-indigo-700 disabled:opacity-50"
            >
              <UserPlus className="h-3.5 w-3.5" />
              {createMutation.isPending ? 'Cadastrando...' : 'Criar Beneficiário'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
