package com.portabilidade.plataforma.application.dto;

import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.enums.OrigemEvento;
import com.portabilidade.plataforma.domain.enums.TipoEventoOperacao;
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
import java.util.UUID;

public final class ApiDtos {

    private ApiDtos() {
    }

    public record ContaRecebimentoDto(
            @NotBlank(message = "Banco e obrigatorio") String banco,
            @NotBlank(message = "Agencia e obrigatoria") String agencia,
            @NotBlank(message = "Conta e obrigatoria") String conta
    ) {
    }

    public record BeneficiarioResumoDto(
            String beneficiarioId,
            String nome,
            String cpfMascarado,
            String convenioId,
            String orgaoPagador,
            boolean autorizado,
            String centralAutorizacaoId,
            Instant autorizadoEm
    ) {
    }

    public record CriarBeneficiarioRequest(
            @NotBlank(message = "Nome e obrigatorio") String nome,
            @NotBlank(message = "CPF e obrigatorio") String cpf,
            @NotBlank(message = "Convenio e obrigatorio") String convenioId,
            @NotBlank(message = "Orgao pagador e obrigatorio") String orgaoPagador,
            @NotBlank(message = "Credor atual e obrigatorio") String credorAtual,
            @NotNull(message = "Conta de origem e obrigatoria") @Valid ContaRecebimentoDto contaOrigem,
            @Min(value = 1, message = "Informe ao menos 1 parcela") @Max(value = 24, message = "Maximo de 24 parcelas") int quantidadeParcelas,
            @NotNull(message = "Valor da parcela e obrigatorio") @DecimalMin(value = "1.00", message = "Valor minimo de R$ 1,00") BigDecimal valorParcela
    ) {
    }

    public record CriarAutorizacaoRequest(
            @NotBlank(message = "beneficiarioId e obrigatorio") String beneficiarioId,
            @NotBlank(message = "convenioId e obrigatorio") String convenioId
    ) {
    }

    public record AutorizacaoDto(
            UUID id,
            String beneficiarioId,
            String beneficiarioNome,
            String convenioId,
            String centralAutorizacaoId,
            String status,
            Instant criadoEm
    ) {
    }

    public record ParcelaAgendaDto(
            String parcelaId,
            String convenioId,
            BigDecimal valor,
            LocalDate dataDesconto,
            String status,
            boolean elegivel,
            String credorAtual,
            ContaRecebimentoDto contaRecebimento
    ) {
    }

    public record CriarOperacaoRequest(
            @NotBlank(message = "beneficiarioId e obrigatorio") String beneficiarioId,
            @NotEmpty(message = "Selecione ao menos uma parcela elegivel") List<@NotBlank String> parcelas,
            @NotNull(message = "Conta de recebimento de destino e obrigatoria") @Valid ContaRecebimentoDto contaRecebimento
    ) {
    }

    public record OperacaoParcelaDto(
            String parcelaId,
            String convenioOrigemId,
            BigDecimal valor,
            LocalDate dataDesconto,
            boolean contaRecebimentoAtualizada,
            ContaRecebimentoDto contaDestino
    ) {
    }

    public record OperacaoDto(
            UUID id,
            String idempotencyKey,
            String beneficiarioId,
            String credorCessionario,
            String protocoloCentral,
            OperacaoStatus status,
            ContaRecebimentoDto contaRecebimento,
            Instant contaAtualizadaEm,
            String motivoRejeicao,
            String erroIntegracao,
            int pollAttempts,
            Instant nextPollAt,
            BigDecimal valorTotal,
            Instant criadoEm,
            Instant atualizadoEm,
            List<OperacaoParcelaDto> parcelas
    ) {
    }

    public record CriarOperacaoResult(
            OperacaoDto operacao,
            boolean idempotentReplay
    ) {
    }

    public record OperacaoEventoDto(
            UUID id,
            UUID operacaoId,
            TipoEventoOperacao tipoEvento,
            OperacaoStatus statusAnterior,
            OperacaoStatus statusNovo,
            OrigemEvento origem,
            Integer httpStatus,
            String detalhe,
            String payloadResumo,
            Instant ocorridoEm
    ) {
    }

    public record ApiErrorResponse(
            String codigo,
            String mensagem,
            Integer httpStatus,
            Instant timestamp
    ) {
    }
}
