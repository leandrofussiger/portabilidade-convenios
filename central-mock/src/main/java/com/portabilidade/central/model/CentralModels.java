package com.portabilidade.central.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CentralModels {

    private CentralModels() {
    }

    public enum ParcelaStatus {
        ABERTA,
        EM_PORTABILIDADE,
        PORTADA,
        LIQUIDADA
    }

    public enum OperacaoStatus {
        PENDENTE,
        CONFIRMADA,
        REJEITADA
    }

    public enum SimulatorMode {
        NORMAL_CONFIRM,
        REJECT_ASYNC,
        TIMEOUT_REGISTER,
        UNAVAILABLE_503,
        MALFORMED_RESPONSE,
        TRANSIENT_POLL_ERROR_THEN_CONFIRM
    }

    public record ContaRecebimento(
            @NotBlank String banco,
            @NotBlank String agencia,
            @NotBlank String conta
    ) {
    }

    public record BeneficiarioCatalogo(
            String beneficiarioId,
            String nome,
            String cpfMascarado,
            String convenioId,
            String orgaoPagador
    ) {
    }

    public record CriarBeneficiarioSimuladoRequest(
            @NotBlank(message = "Nome e obrigatorio") String nome,
            @NotBlank(message = "CPF e obrigatorio") String cpf,
            @NotBlank(message = "Convenio e obrigatorio") String convenioId,
            @NotBlank(message = "Orgao pagador e obrigatorio") String orgaoPagador,
            @NotBlank(message = "Credor atual e obrigatorio") String credorAtual,
            @NotNull(message = "Conta de origem e obrigatoria") @Valid ContaRecebimento contaOrigem,
            @Min(value = 1, message = "Informe ao menos 1 parcela") @Max(value = 24, message = "Maximo de 24 parcelas") int quantidadeParcelas,
            @NotNull(message = "Valor da parcela e obrigatorio") @DecimalMin(value = "1.00", message = "Valor minimo de R$ 1,00") BigDecimal valorParcela
    ) {
    }

    public record ParcelaAgenda(
            String parcelaId,
            String convenioId,
            BigDecimal valor,
            LocalDate dataDesconto,
            ParcelaStatus status,
            String credorAtual,
            ContaRecebimento contaRecebimento
    ) {
    }

    public record AutorizacaoRequest(
            @NotBlank String beneficiarioId,
            @NotBlank String convenioId
    ) {
    }

    public record AutorizacaoResponse(
            String autorizacaoId,
            String beneficiarioId,
            String convenioId,
            String status,
            Instant criadoEm
    ) {
    }

    public record OperacaoPortabilidadeRequest(
            @NotBlank String beneficiarioId,
            @NotEmpty List<@NotBlank String> parcelas,
            @NotBlank String credorCessionario,
            @NotNull @Valid ContaRecebimento contaRecebimento,
            @NotBlank String assinatura
    ) {
    }

    public record ProtocoloResponse(String protocolo) {
    }

    public record StatusOperacaoResponse(
            OperacaoStatus status,
            String motivoRejeicao
    ) {
    }

    public record SimulatorConfig(
            @NotNull SimulatorMode mode,
            long confirmationDelayMs,
            int retryAfterSeconds,
            String rejectReason
    ) {
    }

    public record ErrorResponse(
            String codigo,
            String mensagem,
            Instant timestamp
    ) {
    }
}
