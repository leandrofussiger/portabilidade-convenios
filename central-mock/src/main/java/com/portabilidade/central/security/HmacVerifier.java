package com.portabilidade.central.security;

import com.portabilidade.central.config.CentralProperties;
import com.portabilidade.central.model.CentralModels.OperacaoPortabilidadeRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class HmacVerifier {

    private static final String ALGORITHM = "HmacSHA256";
    private final CentralProperties properties;

    public String signHttpRequest(String method, String path, String timestamp, String rawBody) {
        String canonical = method.toUpperCase() + "\n" + path + "\n" + timestamp + "\n" + (rawBody == null ? "" : rawBody);
        return hmacHex(canonical);
    }

    public String signOperacaoPayload(OperacaoPortabilidadeRequest request) {
        String parcelasSorted = request.parcelas().stream()
                .sorted()
                .collect(Collectors.joining(","));
        String canonical = String.join("|",
                request.beneficiarioId(),
                parcelasSorted,
                request.credorCessionario(),
                request.contaRecebimento().banco(),
                request.contaRecebimento().agencia(),
                request.contaRecebimento().conta()
        );
        return hmacHex(canonical);
    }

    public String signResponseBody(String rawBody) {
        return hmacHex(rawBody == null ? "" : rawBody);
    }

    public void verifyHeaders(String method, String path, String timestampHeader, String signatureHeader, String rawBody) {
        if (timestampHeader == null || timestampHeader.isBlank() || signatureHeader == null || signatureHeader.isBlank()) {
            throw new InvalidSignatureException("Cabecalhos de integridade X-Timestamp e X-Signature sao obrigatorios");
        }

        Instant requestTime;
        try {
            requestTime = Instant.parse(timestampHeader);
        } catch (Exception ex) {
            throw new InvalidSignatureException("Cabecalho X-Timestamp invalido (esperado ISO-8601 UTC)");
        }

        long diffSeconds = Math.abs(Instant.now().getEpochSecond() - requestTime.getEpochSecond());
        if (diffSeconds > properties.timestampToleranceSeconds()) {
            throw new InvalidSignatureException("Timestamp fora da janela permitida de seguranca");
        }

        String expected = signHttpRequest(method, path, timestampHeader, rawBody);
        if (!constantTimeEquals(expected, signatureHeader)) {
            log.warn("Assinatura HMAC do cabecalho X-Signature invalida para {} {}", method, path);
            throw new InvalidSignatureException("Assinatura HMAC do cabecalho X-Signature invalida");
        }
        log.debug("Assinatura HMAC de cabecalho validada com sucesso para {} {}", method, path);
    }

    public void verifyOperacaoSignatureField(OperacaoPortabilidadeRequest request) {
        if (request.assinatura() == null || request.assinatura().isBlank()) {
            throw new InvalidSignatureException("Campo 'assinatura' do payload e obrigatorio");
        }
        String expected = signOperacaoPayload(request);
        if (!constantTimeEquals(expected, request.assinatura())) {
            log.warn("Assinatura HMAC do payload de portabilidade invalida para beneficiario={}", request.beneficiarioId());
            throw new InvalidSignatureException("Assinatura HMAC do payload de portabilidade invalida");
        }
        log.debug("Assinatura HMAC do payload de portabilidade validada para beneficiario={}", request.beneficiarioId());
    }

    private String hmacHex(String content) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(properties.hmacSecret().getBytes(StandardCharsets.UTF_8), ALGORITHM);
            mac.init(keySpec);
            byte[] digest = mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Erro ao calcular assinatura HMAC-SHA256", ex);
        }
    }

    private boolean constantTimeEquals(String expected, String provided) {
        return MessageDigest.isEqual(
                expected.toLowerCase().getBytes(StandardCharsets.UTF_8),
                provided.toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    public static class InvalidSignatureException extends RuntimeException {
        public InvalidSignatureException(String message) {
            super(message);
        }
    }
}
