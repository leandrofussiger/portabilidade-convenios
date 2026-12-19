package com.portabilidade.plataforma.infrastructure.queue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.portabilidade.plataforma.config.PortabilityAsyncProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Adaptador assincrono baseado em Redis Streams (Consumer Group) + Redis Sorted Set (Delayed Retry) + DLQ.
 *
 * - Mensagens prontas entram no Stream `portabilidade:status-poll`.
 * - Retries com `Retry-After` ou backoff exponencial entram no ZSET `portabilidade:status-poll:delayed`
 *   com score = epochMillis do proximo agendamento.
 * - Um script Lua atomico promove mensagens vencidas do ZSET para o Stream sem duplicidade.
 * - Um Consumer Group consome o Stream, processa a consulta de status e executa XACK ao concluir/reagendar.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "portabilidade.async.queue-mode", havingValue = "redis", matchIfMissing = true)
public class RedisStreamPollQueueAdapter implements PortabilityPollQueue {

    private static final DefaultRedisScript<Long> ENSURE_GROUP_SCRIPT = new DefaultRedisScript<>(
            "local ok, err = pcall(redis.call, 'XGROUP', 'CREATE', KEYS[1], ARGV[1], '0', 'MKSTREAM'); return 1",
            Long.class
    );

    private static final DefaultRedisScript<Long> PROMOTE_DUE_SCRIPT = new DefaultRedisScript<>(
            "local items = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, 20)\n" +
            "for _, item in ipairs(items) do\n" +
            "  if redis.call('ZREM', KEYS[1], item) == 1 then\n" +
            "    redis.call('XADD', KEYS[2], '*', 'payload', item)\n" +
            "  end\n" +
            "end\n" +
            "return #items",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final PortabilityAsyncProperties properties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<PollTaskHandler> handlerProvider;
    private volatile boolean groupInitialized = false;

    @PostConstruct
    public void initGroup() {
        ensureConsumerGroup();
    }

    private void ensureConsumerGroup() {
        if (groupInitialized) {
            return;
        }
        try {
            redisTemplate.execute(
                    ENSURE_GROUP_SCRIPT,
                    List.of(properties.streamKey()),
                    properties.consumerGroup()
            );
            groupInitialized = true;
            log.info("Redis Stream Consumer Group pronto: stream={}, group={}",
                    properties.streamKey(), properties.consumerGroup());
        } catch (Exception ex) {
            log.warn("Nao foi possivel inicializar Consumer Group Redis agora ({}); sera tentado novamente", ex.getMessage());
        }
    }

    @Override
    public void enqueueImmediate(PollTaskMessage message) {
        try {
            ensureConsumerGroup();
            String json = objectMapper.writeValueAsString(message);
            redisTemplate.opsForStream().add(
                    StreamRecords.string(Map.of("payload", json)).withStreamKey(properties.streamKey())
            );
            log.info("[REDIS-STREAM] Mensagem publicada em {}: operacao={} attempt={}",
                    properties.streamKey(), message.operacaoId(), message.attempt());
        } catch (Exception ex) {
            log.error("Falha ao publicar no Redis Stream para operacao {} (reconciler assumira fallback): {}",
                    message.operacaoId(), ex.getMessage());
        }
    }

    @Override
    public void scheduleDelayed(PollTaskMessage message, Instant runAt) {
        try {
            String json = objectMapper.writeValueAsString(message);
            double score = (double) runAt.toEpochMilli();
            redisTemplate.opsForZSet().add(properties.delayedZsetKey(), json, score);
            log.info("[REDIS-ZSET] Retry agendado em {}: operacao={} attempt={} runAt={}",
                    properties.delayedZsetKey(), message.operacaoId(), message.attempt(), runAt);
        } catch (Exception ex) {
            log.error("Falha ao agendar retry no Redis ZSET para operacao {}: {}", message.operacaoId(), ex.getMessage());
        }
    }

    @Override
    public void sendToDlq(PollTaskMessage message, String reason) {
        try {
            Map<String, String> payload = Map.of(
                    "operacaoId", message.operacaoId().toString(),
                    "protocolo", message.protocolo() == null ? "" : message.protocolo(),
                    "attempt", String.valueOf(message.attempt()),
                    "reason", reason == null ? "MAX_ATTEMPTS_EXCEEDED" : reason,
                    "failedAt", Instant.now().toString()
            );
            redisTemplate.opsForStream().add(
                    StreamRecords.string(payload).withStreamKey(properties.dlqStreamKey())
            );
            log.warn("Operacao {} enviada para DLQ Redis {}: {}", message.operacaoId(), properties.dlqStreamKey(), reason);
        } catch (Exception ex) {
            log.error("Falha ao enviar operacao {} para DLQ Redis: {}", message.operacaoId(), ex.getMessage());
        }
    }

    @Scheduled(fixedDelay = 500)
    public void promoteDueDelayedTasks() {
        if (!properties.schedulerEnabled()) {
            return;
        }
        try {
            ensureConsumerGroup();
            Long promoted = redisTemplate.execute(
                    PROMOTE_DUE_SCRIPT,
                    List.of(properties.delayedZsetKey(), properties.streamKey()),
                    String.valueOf(Instant.now().toEpochMilli())
            );
            if (promoted != null && promoted > 0) {
                log.info("[REDIS-LUA] Promovidas {} tarefa(s) vencida(s) de {} para {}",
                        promoted, properties.delayedZsetKey(), properties.streamKey());
            }
        } catch (Exception ex) {
            log.debug("Erro ao promover tarefas delayed no Redis: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelay = 400)
    @SuppressWarnings("unchecked")
    public void consumeStreamBatch() {
        if (!properties.schedulerEnabled()) {
            return;
        }
        PollTaskHandler handler = handlerProvider.getIfAvailable();
        if (handler == null) {
            return;
        }
        try {
            ensureConsumerGroup();
            List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().read(
                    Consumer.from(properties.consumerGroup(), properties.consumerName()),
                    StreamReadOptions.empty().count(10),
                    StreamOffset.create(properties.streamKey(), ReadOffset.lastConsumed())
            );
            if (records == null || records.isEmpty()) {
                return;
            }
            for (MapRecord<String, Object, Object> record : records) {
                try {
                    Object rawPayload = record.getValue().get("payload");
                    PollTaskMessage task;
                    if (rawPayload != null) {
                        task = objectMapper.readValue(rawPayload.toString(), PollTaskMessage.class);
                    } else {
                        task = new PollTaskMessage(
                                UUID.fromString(String.valueOf(record.getValue().get("operacaoId"))),
                                String.valueOf(record.getValue().get("protocolo")),
                                Integer.parseInt(String.valueOf(record.getValue().getOrDefault("attempt", "1")))
                        );
                    }
                    handler.handlePollTask(task);
                    redisTemplate.opsForStream().acknowledge(properties.streamKey(), properties.consumerGroup(), record.getId());
                } catch (Exception recordEx) {
                    log.error("Erro ao processar registro {} do Redis Stream: {}", record.getId(), recordEx.getMessage(), recordEx);
                    redisTemplate.opsForStream().acknowledge(properties.streamKey(), properties.consumerGroup(), record.getId());
                }
            }
        } catch (Exception ex) {
            log.debug("Erro ao consumir Redis Stream {}: {}", properties.streamKey(), ex.getMessage());
        }
    }
}
