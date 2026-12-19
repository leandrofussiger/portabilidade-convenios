package com.portabilidade.plataforma.infrastructure.idempotency;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "portabilidade.async.queue-mode", havingValue = "memory")
public class InMemoryIdempotencyLockService implements IdempotencyLockService {

    private final Set<String> activeLocks = ConcurrentHashMap.newKeySet();

    @Override
    public boolean tryAcquire(String idempotencyKey) {
        return activeLocks.add(idempotencyKey);
    }

    @Override
    public void release(String idempotencyKey) {
        activeLocks.remove(idempotencyKey);
    }
}
