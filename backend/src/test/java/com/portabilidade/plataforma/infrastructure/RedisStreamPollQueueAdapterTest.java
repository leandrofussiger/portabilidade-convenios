package com.portabilidade.plataforma.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.portabilidade.plataforma.config.PortabilityAsyncProperties;
import com.portabilidade.plataforma.infrastructure.queue.PollTaskHandler;
import com.portabilidade.plataforma.infrastructure.queue.PollTaskMessage;
import com.portabilidade.plataforma.infrastructure.queue.RedisStreamPollQueueAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StringRecord;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RedisStreamPollQueueAdapterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private StreamOperations<String, Object, Object> streamOperations;

    @Mock
    private ZSetOperations<String, String> zSetOperations;

    @Mock
    private ObjectProvider<PollTaskHandler> handlerProvider;

    private RedisStreamPollQueueAdapter adapter;

    @BeforeEach
    void setUp() {
        PortabilityAsyncProperties props = new PortabilityAsyncProperties(
                "redis",
                "portabilidade:status-poll",
                "portabilidade:status-poll:delayed",
                "portabilidade:status-poll:dlq",
                "portabilidade-workers",
                "worker-test",
                5,
                1000,
                10000,
                20,
                30,
                true
        );
        adapter = new RedisStreamPollQueueAdapter(redisTemplate, props, new ObjectMapper(), handlerProvider);
    }

    @Test
    void devePublicarMensagemNoRedisStreamAoEnfileirarImediatamente() {
        when(redisTemplate.opsForStream()).thenReturn(streamOperations);
        when(streamOperations.add(any(StringRecord.class))).thenReturn(RecordId.of("1700000000000-0"));

        PollTaskMessage msg = new PollTaskMessage(UUID.randomUUID(), "PROT-REDIS-1", 1);
        adapter.enqueueImmediate(msg);

        verify(streamOperations, times(1)).add(any(StringRecord.class));
    }

    @Test
    void deveAgendarRetryNoZSetComScoreEmEpochMillis() {
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        Instant runAt = Instant.now().plusSeconds(5);

        PollTaskMessage msg = new PollTaskMessage(UUID.randomUUID(), "PROT-REDIS-2", 2);
        adapter.scheduleDelayed(msg, runAt);

        verify(zSetOperations, times(1)).add(
                eq("portabilidade:status-poll:delayed"),
                contains("PROT-REDIS-2"),
                eq((double) runAt.toEpochMilli())
        );
    }

    @Test
    void deveExecutarScriptLuaParaPromoverMensagensVencidasDoZSetParaStream() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any())).thenReturn(1L);

        adapter.promoteDueDelayedTasks();

        verify(redisTemplate, atLeastOnce()).execute(
                any(RedisScript.class),
                eq(List.of("portabilidade:status-poll:delayed", "portabilidade:status-poll")),
                any()
        );
    }

    @Test
    void deveEnviarOperacaoParaDeadLetterStreamQuandoFalharDefinitivamente() {
        when(redisTemplate.opsForStream()).thenReturn(streamOperations);
        when(streamOperations.add(any(StringRecord.class))).thenReturn(RecordId.of("1700000000001-0"));

        PollTaskMessage msg = new PollTaskMessage(UUID.randomUUID(), "PROT-DLQ-1", 5);
        adapter.sendToDlq(msg, "MAX_ATTEMPTS_EXCEEDED");

        verify(streamOperations, times(1)).add(any(StringRecord.class));
    }
}
