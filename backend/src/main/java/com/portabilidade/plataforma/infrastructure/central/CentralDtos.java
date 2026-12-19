package com.portabilidade.plataforma.infrastructure.central;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CentralDtos {

    private CentralDtos() {
    }

    public record ContaRecebimentoCentral(
            String banco,
            String agencia,
            String conta
    ) {
    }

    public record BeneficiarioCentral(
            String beneficiarioId,
            String nome,
            String cpfMascarado,
            String convenioId,
            String orgaoPagador
    ) {
    }

    public record AutorizacaoCentralRequest(
            String beneficiarioId,
            String convenioId
    ) {
    }

    public record AutorizacaoCentralResponse(
            String autorizacaoId,
            String beneficiarioId,
            String convenioId,
            String status,
            Instant criadoEm
    ) {
    }

    public record ParcelaAgendaCentral(
            String parcelaId,
            String convenioId,
            BigDecimal valor,
            LocalDate dataDesconto,
            String status,
            String credorAtual,
            ContaRecebimentoCentral contaRecebimento
    ) {
    }

    public record OperacaoPortabilidadeCentralRequest(
            String beneficiarioId,
            List<String> parcelas,
            String credorCessionario,
            ContaRecebimentoCentral contaRecebimento,
            String assinatura
    ) {
    }

    public record ProtocoloCentralResponse(String protocolo) {
    }

    public record StatusOperacaoCentralResponse(
            String status,
            String motivoRejeicao
    ) {
    }

    public record StatusPollResponse(
            boolean pending,
            int retryAfterSeconds,
            int httpStatus,
            String status,
            String motivoRejeicao,
            String rawPayload
    ) {
    }

    public record SimulatorConfigDto(
            String mode,
            long confirmationDelayMs,
            int retryAfterSeconds,
            String rejectReason
    ) {
    }

    public record CriarBeneficiarioCentralRequest(
            String nome,
            String cpf,
            String convenioId,
            String orgaoPagador,
            String credorAtual,
            ContaRecebimentoCentral contaOrigem,
            int quantidadeParcelas,
            BigDecimal valorParcela
    ) {
    }
}
