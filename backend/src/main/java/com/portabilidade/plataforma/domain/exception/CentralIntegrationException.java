package com.portabilidade.plataforma.domain.exception;

import lombok.Getter;

@Getter
public class CentralIntegrationException extends RuntimeException {

    private final String errorCode;
    private final Integer httpStatus;
    private final boolean retryable;
    private final boolean businessRejection;
    private final String rawPayload;

    public CentralIntegrationException(String errorCode,
                                       String message,
                                       Integer httpStatus,
                                       boolean retryable,
                                       boolean businessRejection,
                                       String rawPayload,
                                       Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.retryable = retryable;
        this.businessRejection = businessRejection;
        this.rawPayload = rawPayload;
    }
}
