package com.portabilidade.plataforma.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "portabilidade.central")
public record CentralClientProperties(
        String baseUrl,
        String hmacSecret,
        String credorCessionario,
        int connectTimeoutMs,
        int readTimeoutMs,
        boolean verifyResponseSignature
) {
}
