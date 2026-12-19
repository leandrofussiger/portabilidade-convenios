package com.portabilidade.central.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "central")
public record CentralProperties(
        String hmacSecret,
        long timestampToleranceSeconds,
        long defaultConfirmationDelayMs,
        int defaultRetryAfterSeconds,
        long timeoutSimulationMs
) {
}
