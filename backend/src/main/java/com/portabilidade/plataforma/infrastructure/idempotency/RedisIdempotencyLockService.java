package com.portabilidade.plataforma.infrastructure.idempotency;

import com.portabilidade.plataforma.config.PortabilityAsyncProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "portabilidade.async.queue-mode", havingValue = "redis", matchIfMissing = true)
public class RedisIdempotencyLockService implements IdempotencyLockService {

    private static final String KEY_PREFIX = "portabilidade:idemp-lock:";

    private final StringRedisTemplate redisTemplate;
    private final PortabilityAsyncProperties properties;

    @Override
    public boolean tryAcquire(String idempotencyKey) {
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                    KEY_PREFIX + idempotencyKey,
                    "LOCKED",
                    Duration.ofSeconds(properties.idempotencyLockTtlSeconds())
            );
            return Boolean.TRUE.equals(acquired);
        } catch (Exception ex) {
            // Degradacao graciosa: se o Redis estiver temporariamente indisponivel,
            // a constraint UNIQUE no PostgreSQL continua garantindo idempotencia forte.
            log.warn("Redis indisponivel para lock de idempotencia ({}); delegando garantia ao PostgreSQL", ex.getMessage());
            return true;
        }
    }

    @Override
    public void release(String idempotencyKey) {
        try {
            redisTemplate.delete(KEY_PREFIX + idempotencyKey);
        } catch (Exception ex) {
            log.debug("Falha ao liberar lock Redis para {}: {}", idempotencyKey, ex.getMessage());
        }
    }
}
