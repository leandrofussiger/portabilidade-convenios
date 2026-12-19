package com.portabilidade.plataforma.application.service;

import com.portabilidade.plataforma.api.CorrelationIdFilter;
import com.portabilidade.plataforma.config.PortabilityAsyncProperties;
import com.portabilidade.plataforma.domain.entity.OperacaoParcelaEntity;
import com.portabilidade.plataforma.domain.entity.OperacaoPortabilidadeEntity;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.enums.OrigemEvento;
import com.portabilidade.plataforma.domain.enums.TipoEventoOperacao;
import com.portabilidade.plataforma.domain.exception.CentralIntegrationException;
import com.portabilidade.plataforma.infrastructure.central.CentralConveniosClient;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.StatusPollResponse;
import com.portabilidade.plataforma.infrastructure.queue.PollTaskHandler;
import com.portabilidade.plataforma.infrastructure.queue.PollTaskMessage;
import com.portabilidade.plataforma.infrastructure.queue.PortabilityPollQueue;
import com.portabilidade.plataforma.repository.OperacaoPortabilidadeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PortabilityPollProcessor implements PollTaskHandler {

    private final OperacaoPortabilidadeRepository operacaoRepository;
    private final AuditTrailService auditTrailService;
    private final CentralConveniosClient centralClient;
    private final PortabilityPollQueue pollQueue;
    private final PortabilityAsyncProperties asyncProperties;
    private final TransactionTemplate transactionTemplate;

    @Override
    public void handlePollTask(PollTaskMessage message) {
        String corrId = (message.correlationId() != null && !message.correlationId().isBlank())
                ? message.correlationId()
                : UUID.randomUUID().toString();
        String previousMdc = MDC.get(CorrelationIdFilter.MDC_KEY);
        MDC.put(CorrelationIdFilter.MDC_KEY, corrId);
        try {
            processPollTaskInternal(message, corrId);
        } finally {
            if (previousMdc != null) {
                MDC.put(CorrelationIdFilter.MDC_KEY, previousMdc);
            } else {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            }
        }
    }

    private void processPollTaskInternal(PollTaskMessage message, String corrId) {
        log.info("[WORKER] Processando polling: operacaoId={} protocolo={} attempt={}",
                message.operacaoId(), message.protocolo(), message.attempt());
        Optional<OperacaoPortabilidadeEntity> opt = operacaoRepository.findById(message.operacaoId());
        if (opt.isEmpty()) {
            log.warn("Operacao {} nao encontrada ao processar polling", message.operacaoId());
            return;
        }

        OperacaoPortabilidadeEntity snapshot = opt.get();
        if (snapshot.getStatus().isTerminal() || snapshot.getStatus() != OperacaoStatus.PENDENTE_CONFIRMACAO) {
            log.debug("Ignorando polling para operacao {} pois status atual e {}", snapshot.getId(), snapshot.getStatus());
            return;
        }

        String protocolo = snapshot.getProtocoloCentral();
        if (protocolo == null || protocolo.isBlank()) {
            return;
        }

        try {
            StatusPollResponse pollResponse = centralClient.consultarStatus(protocolo);
            processarRespostaCentral(message, pollResponse, corrId);
        } catch (CentralIntegrationException ex) {
            processarErroIntegracao(message, ex, corrId);
        }
    }

    private void processarRespostaCentral(PollTaskMessage message, StatusPollResponse response, String corrId) {
        if (response.pending()) {
            if (message.attempt() >= asyncProperties.maxPollAttempts()) {
                finalizarComFalhaEDlq(
                        message,
                        "Limite maximo de " + asyncProperties.maxPollAttempts() + " consultas de confirmacao excedido",
                        response.httpStatus(),
                        response.rawPayload()
                );
                return;
            }

            long delayMs = computeBackoffDelayMs(message.attempt(), response.retryAfterSeconds());
            Instant nextPollAt = Instant.now().plusMillis(delayMs);

            Boolean shouldSchedule = transactionTemplate.execute(status -> {
                OperacaoPortabilidadeEntity op = operacaoRepository.findById(message.operacaoId()).orElse(null);
                if (op == null || op.getStatus() != OperacaoStatus.PENDENTE_CONFIRMACAO) {
                    return false;
                }
                op.registrarTentativaPollPendente(message.attempt(), nextPollAt);
                operacaoRepository.save(op);
                auditTrailService.registrar(
                        op.getId(),
                        TipoEventoOperacao.POLL_PENDENTE,
                        OperacaoStatus.PENDENTE_CONFIRMACAO,
                        OperacaoStatus.PENDENTE_CONFIRMACAO,
                        OrigemEvento.WORKER_ASSINCRONO,
                        response.httpStatus(),
                        "Tentativa #" + message.attempt() + ": operacao ainda PENDENTE na Central. Proxima consulta em " + delayMs + "ms",
                        response.rawPayload()
                );
                return true;
            });

            if (Boolean.TRUE.equals(shouldSchedule)) {
                log.info("[WORKER] Operacao {} ainda PENDENTE; reagendando tentativa #{} em {}ms (nextPollAt={})",
                        message.operacaoId(), message.attempt() + 1, delayMs, nextPollAt);
                pollQueue.scheduleDelayed(
                        new PollTaskMessage(message.operacaoId(), message.protocolo(), message.attempt() + 1, corrId),
                        nextPollAt
                );
            }
            return;
        }

        if ("CONFIRMADA".equalsIgnoreCase(response.status())) {
            log.info("[WORKER] Central CONFIRMOU operacao {} (protocolo={}); atualizando conta de recebimento",
                    message.operacaoId(), message.protocolo());
            transactionTemplate.executeWithoutResult(status -> {
                OperacaoPortabilidadeEntity op = operacaoRepository.findById(message.operacaoId()).orElse(null);
                if (op == null || op.getStatus() != OperacaoStatus.PENDENTE_CONFIRMACAO) {
                    return;
                }
                OperacaoStatus anterior = op.getStatus();
                op.confirmarEAtualizarConta();
                operacaoRepository.save(op);

                auditTrailService.registrar(
                        op.getId(),
                        TipoEventoOperacao.OPERACAO_CONFIRMADA,
                        anterior,
                        OperacaoStatus.CONFIRMADA,
                        OrigemEvento.CENTRAL_CONVENIOS,
                        response.httpStatus(),
                        "Central confirmou a portabilidade para o protocolo " + op.getProtocoloCentral(),
                        response.rawPayload()
                );

                String parcelasResumo = op.getParcelas().stream()
                        .map(OperacaoParcelaEntity::getParcelaId)
                        .collect(Collectors.joining(", "));
                auditTrailService.registrar(
                        op.getId(),
                        TipoEventoOperacao.CONTA_RECEBIMENTO_ATUALIZADA,
                        OperacaoStatus.CONFIRMADA,
                        OperacaoStatus.CONFIRMADA,
                        OrigemEvento.PLATAFORMA,
                        null,
                        "Conta de recebimento atualizada para Banco " + op.getContaBanco()
                                + " / Ag " + op.getContaAgencia() + " / Cc " + op.getContaNumero()
                                + " nas parcelas: " + parcelasResumo,
                        "credorCessionario=" + op.getCredorCessionario()
                );
            });
            return;
        }

        if ("REJEITADA".equalsIgnoreCase(response.status())) {
            log.warn("[WORKER] Central REJEITOU operacao {} (protocolo={}): motivo={}",
                    message.operacaoId(), message.protocolo(), response.motivoRejeicao());
            transactionTemplate.executeWithoutResult(status -> {
                OperacaoPortabilidadeEntity op = operacaoRepository.findById(message.operacaoId()).orElse(null);
                if (op == null || op.getStatus() != OperacaoStatus.PENDENTE_CONFIRMACAO) {
                    return;
                }
                OperacaoStatus anterior = op.getStatus();
                String motivo = (response.motivoRejeicao() == null || response.motivoRejeicao().isBlank())
                        ? "Operacao rejeitada pela Central de Convenios"
                        : response.motivoRejeicao();
                op.rejeitar(motivo);
                operacaoRepository.save(op);

                auditTrailService.registrar(
                        op.getId(),
                        TipoEventoOperacao.OPERACAO_REJEITADA,
                        anterior,
                        OperacaoStatus.REJEITADA,
                        OrigemEvento.CENTRAL_CONVENIOS,
                        response.httpStatus(),
                        "Central rejeitou a portabilidade: " + motivo,
                        response.rawPayload()
                );
            });
        }
    }

    private void processarErroIntegracao(PollTaskMessage message, CentralIntegrationException ex, String corrId) {
        if (ex.isRetryable() && message.attempt() < asyncProperties.maxPollAttempts()) {
            long delayMs = computeBackoffDelayMs(message.attempt(), 0);
            Instant nextPollAt = Instant.now().plusMillis(delayMs);

            log.warn("[WORKER] Erro transitorio ({}) no poll #{} da operacao {}; reagendando em {}ms",
                    ex.getErrorCode(), message.attempt(), message.operacaoId(), delayMs);

            Boolean shouldSchedule = transactionTemplate.execute(status -> {
                OperacaoPortabilidadeEntity op = operacaoRepository.findById(message.operacaoId()).orElse(null);
                if (op == null || op.getStatus() != OperacaoStatus.PENDENTE_CONFIRMACAO) {
                    return false;
                }
                op.registrarTentativaPollPendente(message.attempt(), nextPollAt);
                operacaoRepository.save(op);
                auditTrailService.registrar(
                        op.getId(),
                        TipoEventoOperacao.POLL_ERRO_TRANSITORIO,
                        OperacaoStatus.PENDENTE_CONFIRMACAO,
                        OperacaoStatus.PENDENTE_CONFIRMACAO,
                        OrigemEvento.WORKER_ASSINCRONO,
                        ex.getHttpStatus(),
                        "Erro transitorio na tentativa #" + message.attempt() + " (" + ex.getErrorCode() + "): "
                                + ex.getMessage() + ". Reagendado em " + delayMs + "ms",
                        ex.getRawPayload()
                );
                return true;
            });

            if (Boolean.TRUE.equals(shouldSchedule)) {
                pollQueue.scheduleDelayed(
                        new PollTaskMessage(message.operacaoId(), message.protocolo(), message.attempt() + 1, corrId),
                        nextPollAt
                );
            }
            return;
        }

        finalizarComFalhaEDlq(
                message,
                "[" + ex.getErrorCode() + "] " + ex.getMessage(),
                ex.getHttpStatus(),
                ex.getRawPayload()
        );
    }

    private void finalizarComFalhaEDlq(PollTaskMessage message, String motivo, Integer httpStatus, String payload) {
        Boolean marked = transactionTemplate.execute(status -> {
            OperacaoPortabilidadeEntity op = operacaoRepository.findById(message.operacaoId()).orElse(null);
            if (op == null || op.getStatus() != OperacaoStatus.PENDENTE_CONFIRMACAO) {
                return false;
            }
            OperacaoStatus anterior = op.getStatus();
            op.registrarFalhaIntegracao(motivo);
            operacaoRepository.save(op);

            auditTrailService.registrar(
                    op.getId(),
                    TipoEventoOperacao.FALHA_INTEGRACAO,
                    anterior,
                    OperacaoStatus.FALHA_INTEGRACAO,
                    OrigemEvento.WORKER_ASSINCRONO,
                    httpStatus,
                    "Falha definitiva no acompanhamento assincrono: " + motivo,
                    payload
            );
            auditTrailService.registrar(
                    op.getId(),
                    TipoEventoOperacao.ENVIADA_DLQ,
                    OperacaoStatus.FALHA_INTEGRACAO,
                    OperacaoStatus.FALHA_INTEGRACAO,
                    OrigemEvento.WORKER_ASSINCRONO,
                    null,
                    "Tarefa encaminhada para Dead Letter Queue (DLQ) apos tentativa #" + message.attempt(),
                    "protocolo=" + message.protocolo()
            );
            return true;
        });

        if (Boolean.TRUE.equals(marked)) {
            pollQueue.sendToDlq(message, motivo);
        }
    }

    long computeBackoffDelayMs(int attempt, int retryAfterSeconds) {
        long base = Math.max(100L, asyncProperties.baseBackoffMs());
        long max = Math.max(base, asyncProperties.maxBackoffMs());
        long exp = base * (1L << Math.min(Math.max(0, attempt - 1), 6));
        long capped = Math.min(exp, max);
        long jitter = ThreadLocalRandom.current().nextLong(0, Math.max(50L, capped / 5));
        long exponentialWithJitter = Math.min(capped + jitter, max);
        long retryAfterMs = retryAfterSeconds > 0 ? retryAfterSeconds * 1000L : 0L;
        return Math.max(exponentialWithJitter, retryAfterMs);
    }
}
