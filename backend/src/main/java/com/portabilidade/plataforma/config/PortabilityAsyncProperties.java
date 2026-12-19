package com.portabilidade.plataforma.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "portabilidade.async")
public record PortabilityAsyncProperties(
        String queueMode,
        String streamKey,
        String delayedZsetKey,
        String dlqStreamKey,
        String consumerGroup,
        String consumerName,
        int maxPollAttempts,
        long baseBackoffMs,
        long maxBackoffMs,
        long reconcilerStaleSeconds,
        long idempotencyLockTtlSeconds,
        boolean schedulerEnabled
) {
}
