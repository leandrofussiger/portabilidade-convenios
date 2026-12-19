package com.portabilidade.plataforma.domain.exception;

public class RetryableCentralException extends CentralIntegrationException {

    public RetryableCentralException(String errorCode,
                                     String message,
                                     Integer httpStatus,
                                     String rawPayload,
                                     Throwable cause) {
        super(errorCode, message, httpStatus, true, false, rawPayload, cause);
    }
}
