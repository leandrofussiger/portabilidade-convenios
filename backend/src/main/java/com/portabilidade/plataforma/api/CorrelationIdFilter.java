package com.portabilidade.plataforma.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    public static String currentOrGenerate() {
        String existing = MDC.get(MDC_KEY);
        return (existing != null && !existing.isBlank()) ? existing : UUID.randomUUID().toString();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String incoming = request.getHeader(CORRELATION_HEADER);
        String correlationId = (incoming != null && !incoming.isBlank()) ? incoming.trim() : UUID.randomUUID().toString();
        long startNs = System.nanoTime();

        MDC.put(MDC_KEY, correlationId);
        response.setHeader(CORRELATION_HEADER, correlationId);

        String path = request.getRequestURI();
        boolean logRequest = !path.startsWith("/actuator") && !path.startsWith("/swagger") && !path.startsWith("/v3/api-docs");

        if (logRequest) {
            log.info(">>> [BACKEND] {} {}", request.getMethod(), path);
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
            if (logRequest) {
                log.info("<<< [BACKEND] {} {} status={} duration={}ms",
                        request.getMethod(), path, response.getStatus(), elapsedMs);
            }
            MDC.remove(MDC_KEY);
        }
    }
}
