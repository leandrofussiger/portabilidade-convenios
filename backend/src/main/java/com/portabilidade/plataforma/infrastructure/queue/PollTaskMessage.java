package com.portabilidade.plataforma.infrastructure.queue;

import java.util.UUID;

public record PollTaskMessage(
        UUID operacaoId,
        String protocolo,
        int attempt,
        String correlationId
) {
    public PollTaskMessage(UUID operacaoId, String protocolo, int attempt) {
        this(operacaoId, protocolo, attempt, UUID.randomUUID().toString());
    }
}
