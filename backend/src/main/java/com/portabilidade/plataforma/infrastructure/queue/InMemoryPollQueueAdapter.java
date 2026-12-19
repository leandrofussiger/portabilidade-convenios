package com.portabilidade.plataforma.infrastructure.queue;

import com.portabilidade.plataforma.config.PortabilityAsyncProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.TimeUnit;

/**
 * Adaptador em memoria para o profile `local` e testes automatizados sem necessidade de Redis externo.
 * Mantem a mesma semantica de enfileiramento imediato, agendamento delayed e DLQ.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "portabilidade.async.queue-mode", havingValue = "memory")
public class InMemoryPollQueueAdapter implements PortabilityPollQueue {

    private final DelayQueue<DelayedPollItem> queue = new DelayQueue<>();
    private final List<DlqEntry> dlqEntries = new CopyOnWriteArrayList<>();
    private final ObjectProvider<PollTaskHandler> handlerProvider;
    private final PortabilityAsyncProperties asyncProperties;

    @Override
    public void enqueueImmediate(PollTaskMessage message) {
        queue.put(new DelayedPollItem(message, Instant.now()));
    }

    @Override
    public void scheduleDelayed(PollTaskMessage message, Instant runAt) {
        queue.put(new DelayedPollItem(message, runAt));
    }

    @Override
    public void sendToDlq(PollTaskMessage message, String reason) {
        dlqEntries.add(new DlqEntry(message, reason, Instant.now()));
        log.warn("[InMemory DLQ] operacao={} motivo={}", message.operacaoId(), reason);
    }

    @Scheduled(fixedDelay = 200)
    public void drainDueItems() {
        if (!asyncProperties.schedulerEnabled()) {
            return;
        }
        PollTaskHandler handler = handlerProvider.getIfAvailable();
        if (handler == null) {
            return;
        }
        DelayedPollItem item;
        while ((item = queue.poll()) != null) {
            try {
                handler.handlePollTask(item.message);
            } catch (Exception ex) {
                log.error("Erro ao processar item em memoria para operacao {}: {}", item.message.operacaoId(), ex.getMessage(), ex);
            }
        }
    }

    public List<DlqEntry> getDlqEntries() {
        return List.copyOf(dlqEntries);
    }

    public void clearAll() {
        queue.clear();
        dlqEntries.clear();
    }

    public record DlqEntry(PollTaskMessage message, String reason, Instant failedAt) {
    }

    private record DelayedPollItem(PollTaskMessage message, Instant runAt) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            long diffMs = runAt.toEpochMilli() - System.currentTimeMillis();
            return unit.convert(diffMs, TimeUnit.MILLISECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.compare(this.getDelay(TimeUnit.MILLISECONDS), other.getDelay(TimeUnit.MILLISECONDS));
        }
    }
}
