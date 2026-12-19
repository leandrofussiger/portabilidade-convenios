package com.portabilidade.plataforma.api;

import com.portabilidade.plataforma.application.dto.ApiDtos.ApiErrorResponse;
import com.portabilidade.plataforma.domain.exception.BusinessRuleException;
import com.portabilidade.plataforma.domain.exception.CentralIntegrationException;
import com.portabilidade.plataforma.domain.exception.IllegalStateTransitionException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessRuleException.class)
    public ResponseEntity<ApiErrorResponse> handleBusinessRule(BusinessRuleException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case "OPERACAO_NAO_ENCONTRADA" -> HttpStatus.NOT_FOUND;
            case "OPT_IN_NAO_AUTORIZADO" -> HttpStatus.FORBIDDEN;
            case "OPERACAO_EM_PROCESSAMENTO" -> HttpStatus.CONFLICT;
            default -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        return ResponseEntity.status(status)
                .body(new ApiErrorResponse(ex.getCode(), ex.getMessage(), status.value(), Instant.now()));
    }

    @ExceptionHandler(IllegalStateTransitionException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalTransition(IllegalStateTransitionException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiErrorResponse("TRANSICAO_ESTADO_INVALIDA", ex.getMessage(), 409, Instant.now()));
    }

    @ExceptionHandler(CentralIntegrationException.class)
    public ResponseEntity<ApiErrorResponse> handleCentralError(CentralIntegrationException ex) {
        HttpStatus status = ex.isBusinessRejection()
                ? HttpStatus.UNPROCESSABLE_ENTITY
                : HttpStatus.BAD_GATEWAY;
        if (ex.getHttpStatus() != null && ex.getHttpStatus() == 504) {
            status = HttpStatus.GATEWAY_TIMEOUT;
        } else if (ex.getHttpStatus() != null && ex.getHttpStatus() == 503) {
            status = HttpStatus.SERVICE_UNAVAILABLE;
        }
        return ResponseEntity.status(status)
                .body(new ApiErrorResponse(ex.getErrorCode(), ex.getMessage(), status.value(), Instant.now()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse("VALIDACAO_INVALIDA", msg, 400, Instant.now()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleGeneric(Exception ex) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorResponse("ERRO_INTERNO", ex.getMessage(), 500, Instant.now()));
    }
}
