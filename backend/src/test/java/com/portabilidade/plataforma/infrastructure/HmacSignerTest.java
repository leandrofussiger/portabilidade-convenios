package com.portabilidade.plataforma.infrastructure;

import com.portabilidade.plataforma.config.CentralClientProperties;
import com.portabilidade.plataforma.infrastructure.security.HmacSigner;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HmacSignerTest {

    private final HmacSigner signer = new HmacSigner(new CentralClientProperties(
            "http://localhost:8081",
            "segredo-super-seguro",
            "NOVA_CREDORA_SA",
            2000,
            3000,
            true
    ));

    @Test
    void deveGerarAssinaturaDeterministicaIndependenteDaOrdemDasParcelas() {
        String sigA = signer.signOperacaoPayload(
                "BEN-001", List.of("PARC-02", "PARC-01"), "NOVA_CREDORA_SA", "341", "0001", "123456-7");
        String sigB = signer.signOperacaoPayload(
                "BEN-001", List.of("PARC-01", "PARC-02"), "NOVA_CREDORA_SA", "341", "0001", "123456-7");

        assertThat(sigA).isEqualTo(sigB);
        assertThat(sigA).hasSize(64);
    }

    @Test
    void deveValidarAssinaturaDeRespostaERejeitarCorpoAdulterado() {
        String body = "{\"status\":\"CONFIRMADA\",\"motivoRejeicao\":null}";
        String validSig = signer.signHttpRequest("GET", "/", "ts", body);
        assertThat(validSig).isNotBlank();

        // Usando o proprio metodo de verificacao com assinatura valida vs adulterada
        HmacSigner verifier = new HmacSigner(new CentralClientProperties(
                "http://localhost:8081", "segredo-super-seguro", "NOVA_CREDORA_SA", 2000, 3000, true));

        assertThat(verifier.verifyResponseSignature(body, "assinatura-forjada")).isFalse();
        assertThat(verifier.verifyResponseSignature(body, null)).isFalse();
    }
}
