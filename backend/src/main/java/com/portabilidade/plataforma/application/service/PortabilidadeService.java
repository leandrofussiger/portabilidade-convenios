package com.portabilidade.plataforma.application.service;

import com.portabilidade.plataforma.api.CorrelationIdFilter;
import com.portabilidade.plataforma.application.dto.ApiDtos.*;
import com.portabilidade.plataforma.config.CentralClientProperties;
import com.portabilidade.plataforma.config.PortabilityAsyncProperties;
import com.portabilidade.plataforma.domain.entity.OperacaoEventoEntity;
import com.portabilidade.plataforma.domain.entity.OperacaoParcelaEntity;
import com.portabilidade.plataforma.domain.entity.OperacaoPortabilidadeEntity;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.enums.OrigemEvento;
import com.portabilidade.plataforma.domain.enums.TipoEventoOperacao;
import com.portabilidade.plataforma.domain.exception.BusinessRuleException;
import com.portabilidade.plataforma.domain.exception.CentralIntegrationException;
import com.portabilidade.plataforma.infrastructure.cache.PlatformCacheService;
import com.portabilidade.plataforma.infrastructure.central.CentralConveniosClient;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.ContaRecebimentoCentral;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.OperacaoPortabilidadeCentralRequest;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.ParcelaAgendaCentral;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.ProtocoloCentralResponse;
import com.portabilidade.plataforma.infrastructure.idempotency.IdempotencyLockService;
import com.portabilidade.plataforma.infrastructure.queue.PollTaskMessage;
import com.portabilidade.plataforma.infrastructure.queue.PortabilityPollQueue;
import com.portabilidade.plataforma.infrastructure.security.HmacSigner;
import com.portabilidade.plataforma.repository.OperacaoPortabilidadeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PortabilidadeService {

    private final OperacaoPortabilidadeRepository operacaoRepository;
    private final AuditTrailService auditTrailService;
    private final AutorizacaoService autorizacaoService;
    private final CentralConveniosClient centralClient;
    private final HmacSigner hmacSigner;
    private final IdempotencyLockService idempotencyLockService;
    private final PortabilityPollQueue pollQueue;
    private final PlatformCacheService cacheService;
    private final CentralClientProperties centralProperties;
    private final PortabilityAsyncProperties asyncProperties;
    private final TransactionTemplate transactionTemplate;

    public CriarOperacaoResult iniciarPortabilidade(CriarOperacaoRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_OBRIGATORIA", "Cabecalho Idempotency-Key e obrigatorio para registrar portabilidade");
        }

        log.info("Iniciando portabilidade: beneficiario={} parcelas={} idempotencyKey={}",
                request.beneficiarioId(), request.parcelas(), idempotencyKey);

        // Camada 1: verificacao rapida no banco
        Optional<OperacaoPortabilidadeEntity> existente = operacaoRepository.findByIdempotencyKey(idempotencyKey);
        if (existente.isPresent()) {
            log.info("Replay idempotente detectado no banco: idempotencyKey={} operacaoId={} status={}",
                    idempotencyKey, existente.get().getId(), existente.get().getStatus());
            return new CriarOperacaoResult(toDto(existente.get()), true);
        }

        // Camada 2: lock rapido (Redis SET NX ou memoria) para conter duplo clique / rajadas simultaneas
        boolean lockAcquired = idempotencyLockService.tryAcquire(idempotencyKey);
        if (!lockAcquired) {
            log.info("Lock de idempotencia ocupado para key={}, aguardando operacao concorrente...", idempotencyKey);
            OperacaoPortabilidadeEntity aguardada = aguardarOperacaoConcorrente(idempotencyKey);
            if (aguardada != null) {
                log.info("Replay idempotente resolvido apos aguardar lock: operacaoId={}", aguardada.getId());
                return new CriarOperacaoResult(toDto(aguardada), true);
            }
            throw new BusinessRuleException("OPERACAO_EM_PROCESSAMENTO", "Requisicao com esta Idempotency-Key ja esta em processamento");
        }

        try {
            // Re-check apos adquirir lock
            Optional<OperacaoPortabilidadeEntity> recheck = operacaoRepository.findByIdempotencyKey(idempotencyKey);
            if (recheck.isPresent()) {
                return new CriarOperacaoResult(toDto(recheck.get()), true);
            }

            if (!autorizacaoService.possuiAutorizacaoAtiva(request.beneficiarioId())) {
                throw new BusinessRuleException("OPT_IN_NAO_AUTORIZADO", "Beneficiario nao possui autorizacao (opt-in) ativa");
            }

            List<String> parcelaIdsUnicas = new ArrayList<>(new LinkedHashSet<>(request.parcelas()));
            List<ParcelaAgendaCentral> parcelasSelecionadas = validarParcelasElegiveis(request.beneficiarioId(), parcelaIdsUnicas);

            BigDecimal valorTotal = parcelasSelecionadas.stream()
                    .map(ParcelaAgendaCentral::valor)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            // Camada 3: persistencia transacional com UNIQUE(idempotency_key) no PostgreSQL
            OperacaoPortabilidadeEntity operacao;
            try {
                operacao = transactionTemplate.execute(status -> {
                    Optional<OperacaoPortabilidadeEntity> insideTx = operacaoRepository.findByIdempotencyKey(idempotencyKey);
                    if (insideTx.isPresent()) {
                        return insideTx.get();
                    }
                    OperacaoPortabilidadeEntity nova = new OperacaoPortabilidadeEntity(
                            idempotencyKey,
                            request.beneficiarioId(),
                            centralProperties.credorCessionario(),
                            request.contaRecebimento().banco(),
                            request.contaRecebimento().agencia(),
                            request.contaRecebimento().conta(),
                            valorTotal
                    );
                    for (ParcelaAgendaCentral p : parcelasSelecionadas) {
                        nova.adicionarParcela(new OperacaoParcelaEntity(
                                nova,
                                p.parcelaId(),
                                p.convenioId(),
                                p.valor(),
                                p.dataDesconto()
                        ));
                    }
                    OperacaoPortabilidadeEntity salva = operacaoRepository.saveAndFlush(nova);
                    auditTrailService.registrar(
                            salva.getId(),
                            TipoEventoOperacao.OPERACAO_SOLICITADA,
                            null,
                            OperacaoStatus.SOLICITADA,
                            OrigemEvento.PLATAFORMA,
                            null,
                            "Operacao iniciada para " + parcelasSelecionadas.size() + " parcela(s), total R$ " + valorTotal,
                            "parcelas=" + parcelaIdsUnicas + ", contaDestino=" + formatConta(request.contaRecebimento())
                    );
                    return salva;
                });
            } catch (DataIntegrityViolationException raceEx) {
                OperacaoPortabilidadeEntity vencedora = operacaoRepository.findByIdempotencyKey(idempotencyKey)
                        .orElseThrow(() -> raceEx);
                return new CriarOperacaoResult(toDto(vencedora), true);
            }

            if (operacao.getStatus() != OperacaoStatus.SOLICITADA) {
                return new CriarOperacaoResult(toDto(operacao), true);
            }

            OperacaoPortabilidadeEntity atualizada = submeterOperacaoParaCentral(operacao.getId());
            return new CriarOperacaoResult(toDto(atualizada), false);
        } finally {
            idempotencyLockService.release(idempotencyKey);
        }
    }

    public OperacaoDto retentarOperacao(UUID operacaoId) {
        OperacaoPortabilidadeEntity atual = operacaoRepository.findById(operacaoId)
                .orElseThrow(() -> new BusinessRuleException("OPERACAO_NAO_ENCONTRADA", "Operacao nao encontrada: " + operacaoId));

        if (atual.getStatus() != OperacaoStatus.FALHA_INTEGRACAO) {
            throw new BusinessRuleException(
                    "RETENTATIVA_NAO_PERMITIDA",
                    "Apenas operacoes com status FALHA_INTEGRACAO podem ser retentadas (status atual: " + atual.getStatus() + ")"
            );
        }

        // Caso ja possua protocolo na Central, retoma apenas o polling assincrono sem reenviar POST
        if (atual.getProtocoloCentral() != null && !atual.getProtocoloCentral().isBlank()) {
            OperacaoPortabilidadeEntity retomada = transactionTemplate.execute(status -> {
                OperacaoPortabilidadeEntity op = operacaoRepository.findById(operacaoId).orElseThrow();
                OperacaoStatus anterior = op.getStatus();
                op.prepararRetentativaDePolling(Instant.now());
                operacaoRepository.save(op);
                auditTrailService.registrar(
                        op.getId(),
                        TipoEventoOperacao.RETENTATIVA_INICIADA,
                        anterior,
                        op.getStatus(),
                        OrigemEvento.PLATAFORMA,
                        null,
                        "Retentativa de acompanhamento assincrono iniciada para protocolo existente " + op.getProtocoloCentral(),
                        "protocolo=" + op.getProtocoloCentral()
                );
                return op;
            });

            String corrId = CorrelationIdFilter.currentOrGenerate();
            log.info("Enfileirando retentativa de polling para operacao={} protocolo={}", retomada.getId(), retomada.getProtocoloCentral());
            pollQueue.enqueueImmediate(new PollTaskMessage(retomada.getId(), retomada.getProtocoloCentral(), 1, corrId));
            return toDto(retomada);
        }

        // Caso tenha falhado antes de obter protocolo, reenvia usando a MESMA Idempotency-Key original
        transactionTemplate.executeWithoutResult(status -> {
            OperacaoPortabilidadeEntity op = operacaoRepository.findById(operacaoId).orElseThrow();
            OperacaoStatus anterior = op.getStatus();
            op.prepararRetentativaParaSolicitada();
            operacaoRepository.save(op);
            auditTrailService.registrar(
                    op.getId(),
                    TipoEventoOperacao.RETENTATIVA_INICIADA,
                    anterior,
                    op.getStatus(),
                    OrigemEvento.PLATAFORMA,
                    null,
                    "Retentativa de submissao para a Central reutilizando a mesma Idempotency-Key",
                    "idempotencyKey=" + op.getIdempotencyKey()
            );
        });

        OperacaoPortabilidadeEntity reenviada = submeterOperacaoParaCentral(operacaoId);
        return toDto(reenviada);
    }

    private OperacaoPortabilidadeEntity submeterOperacaoParaCentral(UUID operacaoId) {
        OperacaoPortabilidadeEntity snapshot = operacaoRepository.findById(operacaoId).orElseThrow();
        List<String> parcelaIds = snapshot.getParcelas().stream()
                .map(OperacaoParcelaEntity::getParcelaId)
                .toList();

        String assinaturaPayload = hmacSigner.signOperacaoPayload(
                snapshot.getBeneficiarioId(),
                parcelaIds,
                snapshot.getCredorCessionario(),
                snapshot.getContaBanco(),
                snapshot.getContaAgencia(),
                snapshot.getContaNumero()
        );

        OperacaoPortabilidadeCentralRequest centralRequest = new OperacaoPortabilidadeCentralRequest(
                snapshot.getBeneficiarioId(),
                parcelaIds,
                snapshot.getCredorCessionario(),
                new ContaRecebimentoCentral(snapshot.getContaBanco(), snapshot.getContaAgencia(), snapshot.getContaNumero()),
                assinaturaPayload
        );

        try {
            ProtocoloCentralResponse response = centralClient.registrarOperacao(centralRequest, snapshot.getIdempotencyKey());
            Instant firstPollAt = Instant.now().plusMillis(Math.min(1000, asyncProperties.baseBackoffMs()));

            OperacaoPortabilidadeEntity salva = transactionTemplate.execute(status -> {
                OperacaoPortabilidadeEntity op = operacaoRepository.findById(operacaoId).orElseThrow();
                OperacaoStatus anterior = op.getStatus();
                op.marcarPendenteConfirmacao(response.protocolo(), firstPollAt);
                operacaoRepository.save(op);
                auditTrailService.registrar(
                        op.getId(),
                        TipoEventoOperacao.SUBMETIDA_CENTRAL,
                        anterior,
                        op.getStatus(),
                        OrigemEvento.CENTRAL_CONVENIOS,
                        202,
                        "Central aceitou a solicitacao de forma assincrona e emitiu protocolo " + response.protocolo(),
                        "{\"protocolo\":\"" + response.protocolo() + "\"}"
                );
                return op;
            });

            // Enfileira no Redis Stream (ou fila em memoria) propagando o mesmo Correlation ID (UUID)
            String corrId = CorrelationIdFilter.currentOrGenerate();
            log.info("Agendando primeiro polling assincrono: operacaoId={} protocolo={} nextPollAt={}",
                    salva.getId(), salva.getProtocoloCentral(), firstPollAt);
            pollQueue.scheduleDelayed(new PollTaskMessage(salva.getId(), salva.getProtocoloCentral(), 1, corrId), firstPollAt);
            return salva;
        } catch (CentralIntegrationException ex) {
            log.warn("Falha ao submeter operacao {} na Central: code={} httpStatus={} businessRejection={} msg={}",
                    operacaoId, ex.getErrorCode(), ex.getHttpStatus(), ex.isBusinessRejection(), ex.getMessage());
            return transactionTemplate.execute(status -> {
                OperacaoPortabilidadeEntity op = operacaoRepository.findById(operacaoId).orElseThrow();
                OperacaoStatus anterior = op.getStatus();
                if (ex.isBusinessRejection()) {
                    op.rejeitar(ex.getMessage());
                    operacaoRepository.save(op);
                    auditTrailService.registrar(
                            op.getId(),
                            TipoEventoOperacao.OPERACAO_REJEITADA,
                            anterior,
                            op.getStatus(),
                            OrigemEvento.CENTRAL_CONVENIOS,
                            ex.getHttpStatus(),
                            "Operacao rejeitada pela Central no registro: " + ex.getMessage(),
                            ex.getRawPayload()
                    );
                } else {
                    op.registrarFalhaIntegracao("[" + ex.getErrorCode() + "] " + ex.getMessage());
                    operacaoRepository.save(op);
                    auditTrailService.registrar(
                            op.getId(),
                            TipoEventoOperacao.FALHA_INTEGRACAO,
                            anterior,
                            op.getStatus(),
                            OrigemEvento.CENTRAL_CONVENIOS,
                            ex.getHttpStatus(),
                            "Falha na integracao ao registrar operacao: " + ex.getMessage(),
                            ex.getRawPayload()
                    );
                }
                return op;
            });
        }
    }

    private List<ParcelaAgendaCentral> validarParcelasElegiveis(String beneficiarioId, List<String> parcelaIds) {
        List<ParcelaAgendaCentral> agenda = centralClient.consultarAgenda(beneficiarioId);
        Map<String, ParcelaAgendaCentral> porId = agenda.stream()
                .collect(Collectors.toMap(ParcelaAgendaCentral::parcelaId, Function.identity(), (a, b) -> a));

        List<ParcelaAgendaCentral> selecionadas = new ArrayList<>();
        for (String id : parcelaIds) {
            ParcelaAgendaCentral parcela = porId.get(id);
            if (parcela == null) {
                throw new BusinessRuleException("PARCELA_INEXISTENTE", "Parcela " + id + " nao encontrada na agenda do beneficiario");
            }
            if (!"ABERTA".equalsIgnoreCase(parcela.status())) {
                throw new BusinessRuleException(
                        "PARCELA_INELEGIVEL",
                        "Parcela " + id + " nao e elegivel para portabilidade (status atual: " + parcela.status() + ")"
                );
            }
            selecionadas.add(parcela);
        }
        return selecionadas;
    }

    private OperacaoPortabilidadeEntity aguardarOperacaoConcorrente(String idempotencyKey) {
        for (int i = 0; i < 10; i++) {
            Optional<OperacaoPortabilidadeEntity> found = operacaoRepository.findByIdempotencyKey(idempotencyKey);
            if (found.isPresent()) {
                return found.get();
            }
            try {
                Thread.sleep(60);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return null;
    }

    public List<OperacaoDto> listarOperacoes() {
        return operacaoRepository.findAllByOrderByCriadoEmDesc().stream()
                .map(this::toDto)
                .toList();
    }

    public OperacaoDto buscarOperacao(UUID id) {
        return operacaoRepository.findById(id)
                .map(this::toDto)
                .orElseThrow(() -> new BusinessRuleException("OPERACAO_NAO_ENCONTRADA", "Operacao nao encontrada: " + id));
    }

    public List<OperacaoEventoDto> listarEventos(UUID operacaoId) {
        OperacaoPortabilidadeEntity operacao = operacaoRepository.findById(operacaoId)
                .orElseThrow(() -> new BusinessRuleException("OPERACAO_NAO_ENCONTRADA", "Operacao nao encontrada: " + operacaoId));

        // Apenas operacoes em estado terminal (CONFIRMADA / REJEITADA) possuem trilha imutavel definitiva e segura para cache
        if (operacao.getStatus().isTerminal()) {
            Optional<List<OperacaoEventoDto>> cached = cacheService.getEventosTerminais(operacaoId);
            if (cached.isPresent()) {
                return cached.get();
            }
        }

        List<OperacaoEventoDto> eventos = auditTrailService.listarPorOperacao(operacaoId).stream()
                .map(this::toEventoDto)
                .toList();

        if (operacao.getStatus().isTerminal()) {
            cacheService.putEventosTerminais(operacaoId, eventos);
        }

        return eventos;
    }

    public OperacaoDto toDto(OperacaoPortabilidadeEntity entity) {
        List<OperacaoParcelaDto> parcelas = entity.getParcelas().stream()
                .map(p -> new OperacaoParcelaDto(
                        p.getParcelaId(),
                        p.getConvenioOrigemId(),
                        p.getValor(),
                        p.getDataDesconto(),
                        p.isContaRecebimentoAtualizada(),
                        p.isContaRecebimentoAtualizada()
                                ? new ContaRecebimentoDto(p.getContaBancoDestino(), p.getContaAgenciaDestino(), p.getContaNumeroDestino())
                                : null
                ))
                .toList();

        return new OperacaoDto(
                entity.getId(),
                entity.getIdempotencyKey(),
                entity.getBeneficiarioId(),
                entity.getCredorCessionario(),
                entity.getProtocoloCentral(),
                entity.getStatus(),
                new ContaRecebimentoDto(entity.getContaBanco(), entity.getContaAgencia(), entity.getContaNumero()),
                entity.getContaAtualizadaEm(),
                entity.getMotivoRejeicao(),
                entity.getErroIntegracao(),
                entity.getPollAttempts(),
                entity.getNextPollAt(),
                entity.getValorTotal(),
                entity.getCriadoEm(),
                entity.getAtualizadoEm(),
                parcelas
        );
    }

    private OperacaoEventoDto toEventoDto(OperacaoEventoEntity e) {
        return new OperacaoEventoDto(
                e.getId(),
                e.getOperacaoId(),
                e.getTipoEvento(),
                e.getStatusAnterior(),
                e.getStatusNovo(),
                e.getOrigem(),
                e.getHttpStatus(),
                e.getDetalhe(),
                e.getPayloadResumo(),
                e.getOcorridoEm()
        );
    }

    private String formatConta(ContaRecebimentoDto conta) {
        return "Banco " + conta.banco() + " / Ag " + conta.agencia() + " / Cc " + conta.conta();
    }
}
