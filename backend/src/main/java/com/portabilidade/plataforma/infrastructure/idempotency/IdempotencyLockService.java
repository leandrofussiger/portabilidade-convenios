package com.portabilidade.plataforma.infrastructure.idempotency;

public interface IdempotencyLockService {

    /**
     * Tenta adquirir um lock rapido de curta duracao para conter rajadas/duplo clique simultaneo.
     * A garantia definitiva de idempotencia permanece na constraint UNIQUE do PostgreSQL.
     */
    boolean tryAcquire(String idempotencyKey);

    void release(String idempotencyKey);
}
