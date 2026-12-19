package com.portabilidade.plataforma.domain.exception;

import com.portabilidade.plataforma.domain.enums.OperacaoStatus;

public class IllegalStateTransitionException extends RuntimeException {

    public IllegalStateTransitionException(OperacaoStatus from, OperacaoStatus to) {
        super("Transicao de estado nao permitida: " + from + " -> " + to);
    }
}
