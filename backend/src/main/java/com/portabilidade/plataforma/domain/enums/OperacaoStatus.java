package com.portabilidade.plataforma.domain.enums;

import java.util.EnumSet;
import java.util.Set;

public enum OperacaoStatus {
    SOLICITADA,
    PENDENTE_CONFIRMACAO,
    CONFIRMADA,
    REJEITADA,
    FALHA_INTEGRACAO;

    public boolean isTerminal() {
        return this == CONFIRMADA || this == REJEITADA;
    }

    public boolean canTransitionTo(OperacaoStatus target) {
        if (target == null) {
            return false;
        }
        return allowedTransitions().contains(target);
    }

    private Set<OperacaoStatus> allowedTransitions() {
        return switch (this) {
            case SOLICITADA -> EnumSet.of(PENDENTE_CONFIRMACAO, REJEITADA, FALHA_INTEGRACAO);
            case PENDENTE_CONFIRMACAO -> EnumSet.of(PENDENTE_CONFIRMACAO, CONFIRMADA, REJEITADA, FALHA_INTEGRACAO);
            case FALHA_INTEGRACAO -> EnumSet.of(SOLICITADA, PENDENTE_CONFIRMACAO);
            case CONFIRMADA, REJEITADA -> EnumSet.noneOf(OperacaoStatus.class);
        };
    }
}
