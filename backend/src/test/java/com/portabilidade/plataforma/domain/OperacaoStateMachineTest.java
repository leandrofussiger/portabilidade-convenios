package com.portabilidade.plataforma.domain;

import com.portabilidade.plataforma.domain.entity.OperacaoParcelaEntity;
import com.portabilidade.plataforma.domain.entity.OperacaoPortabilidadeEntity;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.exception.IllegalStateTransitionException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperacaoStateMachineTest {

    @Test
    void deveExecutarCicloCompletoDeConfirmacaoEAtualizarContaNasParcelas() {
        OperacaoPortabilidadeEntity op = novaOperacao();
        assertThat(op.getStatus()).isEqualTo(OperacaoStatus.SOLICITADA);

        op.marcarPendenteConfirmacao("PROT-001", Instant.now().plusSeconds(2));
        assertThat(op.getStatus()).isEqualTo(OperacaoStatus.PENDENTE_CONFIRMACAO);
        assertThat(op.getProtocoloCentral()).isEqualTo("PROT-001");

        op.confirmarEAtualizarConta();
        assertThat(op.getStatus()).isEqualTo(OperacaoStatus.CONFIRMADA);
        assertThat(op.getContaAtualizadaEm()).isNotNull();
        assertThat(op.getParcelas()).allSatisfy(p -> {
            assertThat(p.isContaRecebimentoAtualizada()).isTrue();
            assertThat(p.getContaBancoDestino()).isEqualTo("341");
            assertThat(p.getContaAgenciaDestino()).isEqualTo("0001");
            assertThat(p.getContaNumeroDestino()).isEqualTo("123456-7");
        });
    }

    @Test
    void deveBloquearTransicoesAPartirDeEstadosTerminais() {
        OperacaoPortabilidadeEntity confirmada = novaOperacao();
        confirmada.marcarPendenteConfirmacao("PROT-002", Instant.now());
        confirmada.confirmarEAtualizarConta();

        assertThatThrownBy(() -> confirmada.rejeitar("tarde demais"))
                .isInstanceOf(IllegalStateTransitionException.class);
        assertThatThrownBy(() -> confirmada.registrarFalhaIntegracao("erro"))
                .isInstanceOf(IllegalStateTransitionException.class);

        OperacaoPortabilidadeEntity rejeitada = novaOperacao();
        rejeitada.marcarPendenteConfirmacao("PROT-003", Instant.now());
        rejeitada.rejeitar("Parcela bloqueada");

        assertThatThrownBy(rejeitada::confirmarEAtualizarConta)
                .isInstanceOf(IllegalStateTransitionException.class);
    }

    @Test
    void devePermitirRetentativaControladaAPartirDeFalhaIntegracao() {
        OperacaoPortabilidadeEntity op = novaOperacao();
        op.registrarFalhaIntegracao("Timeout Central");
        assertThat(op.getStatus()).isEqualTo(OperacaoStatus.FALHA_INTEGRACAO);

        op.prepararRetentativaParaSolicitada();
        assertThat(op.getStatus()).isEqualTo(OperacaoStatus.SOLICITADA);
        assertThat(op.getErroIntegracao()).isNull();
    }

    private OperacaoPortabilidadeEntity novaOperacao() {
        OperacaoPortabilidadeEntity op = new OperacaoPortabilidadeEntity(
                "idemp-1",
                "BEN-001",
                "NOVA_CREDORA_SA",
                "341",
                "0001",
                "123456-7",
                new BigDecimal("420.50")
        );
        op.adicionarParcela(new OperacaoParcelaEntity(
                op, "PARC-001-01", "CONV-INSS-01", new BigDecimal("420.50"), LocalDate.now().plusMonths(1)
        ));
        return op;
    }
}
