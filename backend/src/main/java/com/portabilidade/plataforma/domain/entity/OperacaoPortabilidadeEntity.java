package com.portabilidade.plataforma.domain.entity;

import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.exception.IllegalStateTransitionException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "operacoes_portabilidade")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OperacaoPortabilidadeEntity {

    @Id
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "beneficiario_id", nullable = false, length = 64)
    private String beneficiarioId;

    @Column(name = "credor_cessionario", nullable = false, length = 120)
    private String credorCessionario;

    @Column(name = "protocolo_central", length = 80)
    private String protocoloCentral;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 40)
    private OperacaoStatus status;

    @Column(name = "conta_banco", nullable = false, length = 16)
    private String contaBanco;

    @Column(name = "conta_agencia", nullable = false, length = 24)
    private String contaAgencia;

    @Column(name = "conta_numero", nullable = false, length = 32)
    private String contaNumero;

    @Column(name = "conta_atualizada_em")
    private Instant contaAtualizadaEm;

    @Column(name = "motivo_rejeicao")
    private String motivoRejeicao;

    @Column(name = "erro_integracao")
    private String erroIntegracao;

    @Column(name = "poll_attempts", nullable = false)
    private int pollAttempts;

    @Column(name = "next_poll_at")
    private Instant nextPollAt;

    @Column(name = "valor_total", nullable = false, precision = 15, scale = 2)
    private BigDecimal valorTotal;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "operacao", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<OperacaoParcelaEntity> parcelas = new ArrayList<>();

    public OperacaoPortabilidadeEntity(String idempotencyKey,
                                       String beneficiarioId,
                                       String credorCessionario,
                                       String contaBanco,
                                       String contaAgencia,
                                       String contaNumero,
                                       BigDecimal valorTotal) {
        this.id = UUID.randomUUID();
        this.idempotencyKey = idempotencyKey;
        this.beneficiarioId = beneficiarioId;
        this.credorCessionario = credorCessionario;
        this.contaBanco = contaBanco;
        this.contaAgencia = contaAgencia;
        this.contaNumero = contaNumero;
        this.valorTotal = valorTotal;
        this.status = OperacaoStatus.SOLICITADA;
        this.pollAttempts = 0;
        Instant now = Instant.now();
        this.criadoEm = now;
        this.atualizadoEm = now;
    }

    public void adicionarParcela(OperacaoParcelaEntity parcela) {
        this.parcelas.add(parcela);
    }

    public List<OperacaoParcelaEntity> getParcelas() {
        return Collections.unmodifiableList(parcelas);
    }

    private void transitionTo(OperacaoStatus target) {
        if (!this.status.canTransitionTo(target)) {
            throw new IllegalStateTransitionException(this.status, target);
        }
        this.status = target;
        this.atualizadoEm = Instant.now();
    }

    public void marcarPendenteConfirmacao(String protocolo, Instant nextPollAt) {
        transitionTo(OperacaoStatus.PENDENTE_CONFIRMACAO);
        this.protocoloCentral = protocolo;
        this.erroIntegracao = null;
        this.nextPollAt = nextPollAt;
    }

    public void registrarTentativaPollPendente(int attempt, Instant nextPollAt) {
        transitionTo(OperacaoStatus.PENDENTE_CONFIRMACAO);
        this.pollAttempts = attempt;
        this.nextPollAt = nextPollAt;
    }

    public void confirmarEAtualizarConta() {
        transitionTo(OperacaoStatus.CONFIRMADA);
        this.erroIntegracao = null;
        this.motivoRejeicao = null;
        this.nextPollAt = null;
        this.contaAtualizadaEm = Instant.now();
        for (OperacaoParcelaEntity parcela : this.parcelas) {
            parcela.aplicarAtualizacaoContaRecebimento(this.contaBanco, this.contaAgencia, this.contaNumero);
        }
    }

    public void rejeitar(String motivo) {
        transitionTo(OperacaoStatus.REJEITADA);
        this.motivoRejeicao = motivo;
        this.erroIntegracao = null;
        this.nextPollAt = null;
    }

    public void registrarFalhaIntegracao(String erro) {
        transitionTo(OperacaoStatus.FALHA_INTEGRACAO);
        this.erroIntegracao = erro;
        this.nextPollAt = null;
    }

    public void prepararRetentativaParaSolicitada() {
        transitionTo(OperacaoStatus.SOLICITADA);
        this.erroIntegracao = null;
    }

    public void prepararRetentativaDePolling(Instant nextPollAt) {
        transitionTo(OperacaoStatus.PENDENTE_CONFIRMACAO);
        this.erroIntegracao = null;
        this.pollAttempts = 0;
        this.nextPollAt = nextPollAt;
    }
}
