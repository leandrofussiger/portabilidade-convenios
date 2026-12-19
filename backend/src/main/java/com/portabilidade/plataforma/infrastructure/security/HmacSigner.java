package com.portabilidade.plataforma.infrastructure.security;

import com.portabilidade.plataforma.config.CentralClientProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class HmacSigner {

    private static final String ALGORITHM = "HmacSHA256";
    private final CentralClientProperties properties;

    public String signHttpRequest(String method, String path, String timestamp, String rawBody) {
        String canonical = method.toUpperCase() + "\n" + path + "\n" + timestamp + "\n" + (rawBody == null ? "" : rawBody);
        return hmacHex(canonical);
    }

    public String signOperacaoPayload(String beneficiarioId,
                                      List<String> parcelas,
                                      String credorCessionario,
                                      String banco,
                                      String agencia,
                                      String conta) {
        String parcelasSorted = parcelas.stream()
                .sorted()
                .collect(Collectors.joining(","));
        String canonical = String.join("|",
                beneficiarioId,
                parcelasSorted,
                credorCessionario,
                banco,
                agencia,
                conta
        );
        return hmacHex(canonical);
    }

    public boolean verifyResponseSignature(String rawBody, String providedSignature) {
        if (!properties.verifyResponseSignature()) {
            return true;
        }
        if (providedSignature == null || providedSignature.isBlank()) {
            return false;
        }
        String expected = hmacHex(rawBody == null ? "" : rawBody);
        return MessageDigest.isEqual(
                expected.toLowerCase().getBytes(StandardCharsets.UTF_8),
                providedSignature.toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    private String hmacHex(String content) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(properties.hmacSecret().getBytes(StandardCharsets.UTF_8), ALGORITHM);
            mac.init(keySpec);
            byte[] digest = mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Falha ao calcular HMAC-SHA256", ex);
        }
    }
}
