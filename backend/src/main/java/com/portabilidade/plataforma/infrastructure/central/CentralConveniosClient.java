package com.portabilidade.plataforma.infrastructure.central;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portabilidade.plataforma.api.CorrelationIdFilter;
import com.portabilidade.plataforma.domain.exception.CentralIntegrationException;
import com.portabilidade.plataforma.domain.exception.RetryableCentralException;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.*;
import com.portabilidade.plataforma.infrastructure.security.HmacSigner;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class CentralConveniosClient {

    private final RestClient restClient;
    private final HmacSigner hmacSigner;
    private final ObjectMapper objectMapper;

    public List<BeneficiarioCentral> listarBeneficiarios() {
        try {
            log.debug("Consultando catalogo de beneficiarios na Central");
            String raw = restClient.get()
                    .uri("/beneficiarios")
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .retrieve()
                    .body(String.class);
            return objectMapper.readValue(raw, new TypeReference<>() {
            });
        } catch (Exception ex) {
            throw translateException("listarBeneficiarios", ex);
        }
    }

    public AutorizacaoCentralResponse registrarAutorizacao(String beneficiarioId, String convenioId) {
        String path = "/autorizacoes";
        try {
            String body = objectMapper.writeValueAsString(new AutorizacaoCentralRequest(beneficiarioId, convenioId));
            String ts = Instant.now().toString();
            String sig = hmacSigner.signHttpRequest("POST", path, ts, body);

            log.info("Enviando opt-in assinado (HMAC) para Central: beneficiario={} convenio={}", beneficiarioId, convenioId);
            String raw = restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .header("X-Timestamp", ts)
                    .header("X-Signature", sig)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            AutorizacaoCentralResponse resp = objectMapper.readValue(raw, AutorizacaoCentralResponse.class);
            log.info("Central confirmou opt-in: autorizacaoId={} beneficiario={}", resp.autorizacaoId(), beneficiarioId);
            return resp;
        } catch (Exception ex) {
            throw translateException("registrarAutorizacao", ex);
        }
    }

    public List<ParcelaAgendaCentral> consultarAgenda(String beneficiarioId) {
        try {
            log.info("Consultando agenda futura na Central para beneficiario={}", beneficiarioId);
            String raw = restClient.get()
                    .uri("/beneficiarios/{id}/agenda", beneficiarioId)
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .retrieve()
                    .body(String.class);
            List<ParcelaAgendaCentral> parcelas = objectMapper.readValue(raw, new TypeReference<>() {
            });
            log.info("Central retornou {} parcela(s) na agenda de beneficiario={}", parcelas.size(), beneficiarioId);
            return parcelas;
        } catch (Exception ex) {
            throw translateException("consultarAgenda", ex);
        }
    }

    @Retry(name = "centralRegister")
    @CircuitBreaker(name = "centralConvenios", fallbackMethod = "registrarOperacaoCircuitBreakerFallback")
    public ProtocoloCentralResponse registrarOperacao(OperacaoPortabilidadeCentralRequest request, String idempotencyKey) {
        String path = "/operacoes-portabilidade";
        try {
            String body = objectMapper.writeValueAsString(request);
            String ts = Instant.now().toString();
            String sig = hmacSigner.signHttpRequest("POST", path, ts, body);

            log.info("Enviando portabilidade assinada (HMAC) para Central: beneficiario={} parcelas={} idempotencyKey={}",
                    request.beneficiarioId(), request.parcelas(), idempotencyKey);
            ResponseEntity<String> entity = restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .header("Idempotency-Key", idempotencyKey)
                    .header("X-Timestamp", ts)
                    .header("X-Signature", sig)
                    .body(body)
                    .retrieve()
                    .toEntity(String.class);

            String rawBody = entity.getBody();
            if (rawBody == null || rawBody.isBlank()) {
                throw new CentralIntegrationException(
                        "RESPOSTA_INESPERADA",
                        "Central retornou corpo vazio ao registrar operacao de portabilidade",
                        entity.getStatusCode().value(),
                        false,
                        false,
                        rawBody,
                        null
                );
            }

            String responseSig = entity.getHeaders().getFirst("X-Signature");
            if (responseSig != null && !hmacSigner.verifyResponseSignature(rawBody, responseSig)) {
                throw new CentralIntegrationException(
                        "ASSINATURA_RESPOSTA_INVALIDA",
                        "Assinatura HMAC da resposta da Central e invalida",
                        entity.getStatusCode().value(),
                        false,
                        false,
                        rawBody,
                        null
                );
            }

            ProtocoloCentralResponse parsed;
            try {
                parsed = objectMapper.readValue(rawBody, ProtocoloCentralResponse.class);
            } catch (Exception parseEx) {
                throw new CentralIntegrationException(
                        "RESPOSTA_MALFORMADA",
                        "Central retornou payload JSON inesperado ao registrar operacao",
                        entity.getStatusCode().value(),
                        false,
                        false,
                        rawBody,
                        parseEx
                );
            }

            if (parsed.protocolo() == null || parsed.protocolo().isBlank()) {
                throw new CentralIntegrationException(
                        "PROTOCOLO_AUSENTE",
                        "Central respondeu sem numero de protocolo valido",
                        entity.getStatusCode().value(),
                        false,
                        false,
                        rawBody,
                        null
                );
            }

            log.info("Central aceitou operacao (HTTP {}): protocolo={} idempotencyKey={}",
                    entity.getStatusCode().value(), parsed.protocolo(), idempotencyKey);
            return parsed;
        } catch (CentralIntegrationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw translateException("registrarOperacao", ex);
        }
    }

    @SuppressWarnings("unused")
    private ProtocoloCentralResponse registrarOperacaoCircuitBreakerFallback(
            OperacaoPortabilidadeCentralRequest request,
            String idempotencyKey,
            CallNotPermittedException ex
    ) {
        log.warn("[CIRCUIT-BREAKER] Circuito ABERTO para Central de Convenios — bloqueando chamada fail-fast (beneficiario={}, idempotencyKey={})",
                request.beneficiarioId(), idempotencyKey);
        throw new CentralIntegrationException(
                "CIRCUIT_BREAKER_ABERTO",
                "Circuito de protecao ABERTO devido a instabilidade consecutiva da Central de Convenios. Aguarde alguns segundos e clique em Retentar.",
                503,
                false,
                false,
                ex.getMessage(),
                ex
        );
    }

    public StatusPollResponse consultarStatus(String protocolo) {
        try {
            log.info("Consultando status assincrono na Central: protocolo={}", protocolo);
            ResponseEntity<String> entity = restClient.get()
                    .uri("/operacoes-portabilidade/{protocolo}", protocolo)
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .retrieve()
                    .toEntity(String.class);

            int statusCode = entity.getStatusCode().value();
            if (statusCode == HttpStatus.NO_CONTENT.value()) {
                int retryAfter = parseRetryAfter(entity.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
                log.info("Central retornou 204 No Content (Retry-After={}s) para protocolo={}", retryAfter, protocolo);
                return new StatusPollResponse(true, retryAfter, statusCode, "PENDENTE", null, "204 No Content (Retry-After: " + retryAfter + "s)");
            }

            String rawBody = entity.getBody();
            if (rawBody == null || rawBody.isBlank()) {
                throw new CentralIntegrationException(
                        "RESPOSTA_INESPERADA",
                        "Central retornou corpo vazio na consulta de status",
                        statusCode,
                        false,
                        false,
                        rawBody,
                        null
                );
            }

            String responseSig = entity.getHeaders().getFirst("X-Signature");
            if (responseSig != null && !hmacSigner.verifyResponseSignature(rawBody, responseSig)) {
                throw new CentralIntegrationException(
                        "ASSINATURA_RESPOSTA_INVALIDA",
                        "Falha na verificacao de integridade (HMAC) da resposta de status da Central",
                        statusCode,
                        false,
                        false,
                        rawBody,
                        null
                );
            }

            StatusOperacaoCentralResponse parsed;
            try {
                parsed = objectMapper.readValue(rawBody, StatusOperacaoCentralResponse.class);
            } catch (Exception parseEx) {
                throw new CentralIntegrationException(
                        "RESPOSTA_MALFORMADA",
                        "Central retornou JSON invalido na consulta de status",
                        statusCode,
                        false,
                        false,
                        rawBody,
                        parseEx
                );
            }

            if (parsed.status() == null || parsed.status().isBlank()) {
                throw new CentralIntegrationException(
                        "RESPOSTA_INESPERADA",
                        "Campo status ausente no retorno da Central",
                        statusCode,
                        false,
                        false,
                        rawBody,
                        null
                );
            }

            if ("PENDENTE".equalsIgnoreCase(parsed.status())) {
                int retryAfter = parseRetryAfter(entity.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
                return new StatusPollResponse(true, retryAfter, statusCode, "PENDENTE", null, rawBody);
            }

            if (!"CONFIRMADA".equalsIgnoreCase(parsed.status()) && !"REJEITADA".equalsIgnoreCase(parsed.status())) {
                throw new CentralIntegrationException(
                        "STATUS_DESCONHECIDO",
                        "Central retornou status nao reconhecido: " + parsed.status(),
                        statusCode,
                        false,
                        false,
                        rawBody,
                        null
                );
            }

            return new StatusPollResponse(false, 0, statusCode, parsed.status().toUpperCase(), parsed.motivoRejeicao(), rawBody);
        } catch (CentralIntegrationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw translateException("consultarStatus", ex);
        }
    }

    public SimulatorConfigDto getSimulatorConfig() {
        try {
            return restClient.get()
                    .uri("/simulador/config")
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .retrieve()
                    .body(SimulatorConfigDto.class);
        } catch (Exception ex) {
            throw translateException("getSimulatorConfig", ex);
        }
    }

    public SimulatorConfigDto updateSimulatorConfig(SimulatorConfigDto config) {
        try {
            log.info("Atualizando configuracao do simulador na Central: mode={}", config.mode());
            return restClient.put()
                    .uri("/simulador/config")
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(config)
                    .retrieve()
                    .body(SimulatorConfigDto.class);
        } catch (Exception ex) {
            throw translateException("updateSimulatorConfig", ex);
        }
    }

    public SimulatorConfigDto resetSimulator() {
        try {
            log.info("Solicitando reset do simulador na Central");
            return restClient.post()
                    .uri("/simulador/reset")
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .retrieve()
                    .body(SimulatorConfigDto.class);
        } catch (Exception ex) {
            throw translateException("resetSimulator", ex);
        }
    }

    public BeneficiarioCentral criarBeneficiarioSimulado(CriarBeneficiarioCentralRequest request) {
        try {
            log.info("Criando novo beneficiario no simulador da Central: nome='{}' convenio={} parcelas={}",
                    request.nome(), request.convenioId(), request.quantidadeParcelas());
            return restClient.post()
                    .uri("/simulador/beneficiarios")
                    .header(CorrelationIdFilter.CORRELATION_HEADER, CorrelationIdFilter.currentOrGenerate())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(BeneficiarioCentral.class);
        } catch (Exception ex) {
            throw translateException("criarBeneficiarioSimulado", ex);
        }
    }

    private int parseRetryAfter(String header) {
        if (header == null || header.isBlank()) {
            return 2;
        }
        try {
            return Math.max(1, Integer.parseInt(header.trim()));
        } catch (NumberFormatException ex) {
            return 2;
        }
    }

    private CentralIntegrationException translateException(String operation, Exception ex) {
        if (ex instanceof CentralIntegrationException cie) {
            return cie;
        }
        if (ex instanceof HttpStatusCodeException httpEx) {
            int code = httpEx.getStatusCode().value();
            String body = httpEx.getResponseBodyAsString();
            if (code >= 500 || code == 429) {
                return new RetryableCentralException(
                        "CENTRAL_INDISPONIVEL",
                        "Central de Convenios indisponivel (HTTP " + code + ") durante " + operation,
                        code,
                        body,
                        httpEx
                );
            }
            if (code == 401) {
                return new CentralIntegrationException(
                        "ASSINATURA_REJEITADA",
                        "Central rejeitou a assinatura HMAC da requisicao (HTTP 401)",
                        code,
                        false,
                        false,
                        body,
                        httpEx
                );
            }
            if (code == 422 || code == 403 || code == 400 || code == 404) {
                return new CentralIntegrationException(
                        "REJEICAO_CENTRAL",
                        extractErrorMessage(body, "Central recusou a operacao (HTTP " + code + ")"),
                        code,
                        false,
                        code == 422 || code == 403,
                        body,
                        httpEx
                );
            }
            return new CentralIntegrationException(
                    "ERRO_HTTP_CENTRAL",
                    "Erro HTTP inesperado da Central (" + code + ") em " + operation,
                    code,
                    false,
                    false,
                    body,
                    httpEx
            );
        }
        if (ex instanceof ResourceAccessException || hasCause(ex, SocketTimeoutException.class) || hasCause(ex, java.io.IOException.class)) {
            boolean isTimeout = hasCause(ex, SocketTimeoutException.class)
                    || (ex.getMessage() != null && ex.getMessage().toLowerCase().contains("timed out"));
            return new RetryableCentralException(
                    isTimeout ? "CENTRAL_TIMEOUT" : "CENTRAL_INACESSIVEL",
                    isTimeout
                            ? "Timeout ao aguardar resposta da Central de Convenios em " + operation
                            : "Falha de rede/conexao com a Central de Convenios em " + operation,
                    504,
                    ex.getMessage(),
                    ex
            );
        }
        return new CentralIntegrationException(
                "ERRO_INTEGRACAO_CENTRAL",
                "Erro inesperado na integracao com a Central em " + operation + ": " + ex.getMessage(),
                null,
                false,
                false,
                ex.getMessage(),
                ex
        );
    }

    private String extractErrorMessage(String rawBody, String fallback) {
        if (rawBody == null || rawBody.isBlank()) {
            return fallback;
        }
        try {
            var node = objectMapper.readTree(rawBody);
            if (node.hasNonNull("mensagem")) {
                return node.get("mensagem").asText();
            }
            if (node.hasNonNull("message")) {
                return node.get("message").asText();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> target) {
        Throwable current = throwable;
        while (current != null) {
            if (target.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
