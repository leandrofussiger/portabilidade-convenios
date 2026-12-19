package com.portabilidade.plataforma.application.service;

import com.portabilidade.plataforma.config.PortabilityAsyncProperties;
import com.portabilidade.plataforma.domain.entity.OperacaoPortabilidadeEntity;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.infrastructure.queue.PollTaskMessage;
import com.portabilidade.plataforma.infrastructure.queue.PortabilityPollQueue;
import com.portabilidade.plataforma.repository.OperacaoPortabilidadeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Reconciliador periodico baseado no PostgreSQL (Source of Truth) para mitigar cenarios
 * de dual-write ou reinicio do Redis, garantindo entrega at-least-once para operacoes pendentes.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PendingOperationReconciler {

    private final OperacaoPortabilidadeRepository operacaoRepository;
    private final PortabilityPollQueue pollQueue;
    private final PortabilityAsyncProperties asyncProperties;

    @Scheduled(fixedDelay = 15000)
    public void reconcileStalePendingOperations() {
        if (!asyncProperties.schedulerEnabled()) {
            return;
        }
        Instant cutoff = Instant.now().minusSeconds(asyncProperties.reconcilerStaleSeconds());
        List<OperacaoPortabilidadeEntity> stale = operacaoRepository
                .findByStatusAndAtualizadoEmBefore(OperacaoStatus.PENDENTE_CONFIRMACAO, cutoff);

        for (OperacaoPortabilidadeEntity op : stale) {
            if (op.getProtocoloCentral() == null || op.getProtocoloCentral().isBlank()) {
                continue;
            }
            if (op.getNextPollAt() != null && op.getNextPollAt().isAfter(Instant.now())) {
                continue;
            }
            int nextAttempt = Math.max(1, op.getPollAttempts() + 1);
            log.info("Reconciler republicando operacao pendente {} (protocolo={}, attempt={})",
                    op.getId(), op.getProtocoloCentral(), nextAttempt);
            pollQueue.enqueueImmediate(new PollTaskMessage(op.getId(), op.getProtocoloCentral(), nextAttempt));
        }
    }
}
