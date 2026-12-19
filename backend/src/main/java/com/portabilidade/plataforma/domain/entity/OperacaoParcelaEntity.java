package com.portabilidade.plataforma.domain.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "operacao_parcelas")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OperacaoParcelaEntity {

    @Id
    private UUID id;

    @Getter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "operacao_id", nullable = false)
    private OperacaoPortabilidadeEntity operacao;

    @Column(name = "parcela_id", nullable = false, length = 64)
    private String parcelaId;

    @Column(name = "convenio_origem_id", nullable = false, length = 64)
    private String convenioOrigemId;

    @Column(name = "valor", nullable = false, precision = 15, scale = 2)
    private BigDecimal valor;

    @Column(name = "data_desconto", nullable = false)
    private LocalDate dataDesconto;

    @Column(name = "conta_recebimento_atualizada", nullable = false)
    private boolean contaRecebimentoAtualizada;

    @Column(name = "conta_banco_destino", length = 16)
    private String contaBancoDestino;

    @Column(name = "conta_agencia_destino", length = 24)
    private String contaAgenciaDestino;

    @Column(name = "conta_numero_destino", length = 32)
    private String contaNumeroDestino;

    public OperacaoParcelaEntity(OperacaoPortabilidadeEntity operacao,
                                 String parcelaId,
                                 String convenioOrigemId,
                                 BigDecimal valor,
                                 LocalDate dataDesconto) {
        this.id = UUID.randomUUID();
        this.operacao = operacao;
        this.parcelaId = parcelaId;
        this.convenioOrigemId = convenioOrigemId;
        this.valor = valor;
        this.dataDesconto = dataDesconto;
        this.contaRecebimentoAtualizada = false;
    }

    public void aplicarAtualizacaoContaRecebimento(String banco, String agencia, String numero) {
        this.contaRecebimentoAtualizada = true;
        this.contaBancoDestino = banco;
        this.contaAgenciaDestino = agencia;
        this.contaNumeroDestino = numero;
    }
}
