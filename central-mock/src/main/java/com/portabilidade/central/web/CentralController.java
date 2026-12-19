package com.portabilidade.central.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.portabilidade.central.model.CentralModels.*;
import com.portabilidade.central.security.HmacVerifier;
import com.portabilidade.central.service.CentralRegistryService;
import com.portabilidade.central.service.CentralRegistryService.PollResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequiredArgsConstructor
@Tag(name = "Central de Convênios", description = "Endpoints simulados da Central externa (opt-in, agenda e portabilidade assíncrona)")
public class CentralController {

    private final CentralRegistryService registryService;
    private final HmacVerifier hmacVerifier;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    @Operation(summary = "Listar beneficiários cadastrados no seed da Central")
    @GetMapping("/beneficiarios")
    public List<BeneficiarioCatalogo> listarBeneficiarios() {
        return registryService.listarBeneficiarios();
    }

    @Operation(summary = "Registrar autorização (opt-in) do beneficiário", description = "Exige cabeçalhos HMAC X-Timestamp e X-Signature")
    @PostMapping(value = "/autorizacoes", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AutorizacaoResponse> registrarAutorizacao(
            @Parameter(description = "Timestamp UTC ISO-8601") @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @Parameter(description = "Assinatura HMAC-SHA256 da requisição") @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestBody String rawBody
    ) throws Exception {
        hmacVerifier.verifyHeaders("POST", "/autorizacoes", timestamp, signature, rawBody);
        AutorizacaoRequest request = parseAndValidate(rawBody, AutorizacaoRequest.class);
        AutorizacaoResponse response = registryService.registrarAutorizacao(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "Consultar agenda de descontos futuros de um beneficiário autorizado")
    @GetMapping(value = "/beneficiarios/{beneficiarioId}/agenda", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ParcelaAgenda>> consultarAgenda(@PathVariable String beneficiarioId) {
        return ResponseEntity.ok(registryService.consultarAgenda(beneficiarioId));
    }

    @Operation(summary = "Registrar operação de portabilidade (assíncrono 202 + protocolo)", description = "Valida assinatura HMAC, opt-in, elegibilidade e aplica idempotência por Idempotency-Key")
    @PostMapping(value = "/operacoes-portabilidade", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> registrarOperacao(
            @Parameter(description = "Chave única de idempotência") @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Parameter(description = "Timestamp UTC ISO-8601") @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @Parameter(description = "Assinatura HMAC-SHA256 da requisição") @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestBody String rawBody
    ) throws Exception {
        hmacVerifier.verifyHeaders("POST", "/operacoes-portabilidade", timestamp, signature, rawBody);
        OperacaoPortabilidadeRequest request = parseAndValidate(rawBody, OperacaoPortabilidadeRequest.class);
        hmacVerifier.verifyOperacaoSignatureField(request);

        if (registryService.getSimulatorConfig().mode() == SimulatorMode.MALFORMED_RESPONSE) {
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"protocolo_invalido_malformado\":");
        }

        ProtocoloResponse response = registryService.registrarOperacao(request, idempotencyKey);
        String json = objectMapper.writeValueAsString(response);
        String responseSig = hmacVerifier.signResponseBody(json);

        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Signature", responseSig)
                .body(json);
    }

    @Operation(summary = "Consultar status assíncrono da operação por protocolo", description = "Retorna 204 + Retry-After enquanto PENDENTE; 200 com CONFIRMADA ou REJEITADA ao finalizar")
    @GetMapping(value = "/operacoes-portabilidade/{protocolo}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> consultarStatus(@PathVariable String protocolo) throws Exception {
        if (registryService.getSimulatorConfig().mode() == SimulatorMode.MALFORMED_RESPONSE) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"status\":\"DESCONHECIDO_QUEBRADO");
        }

        PollResult result = registryService.consultarStatus(protocolo);
        if (result.pending()) {
            return ResponseEntity.noContent()
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(result.retryAfterSeconds()))
                    .build();
        }

        String json = objectMapper.writeValueAsString(result.response());
        String responseSig = hmacVerifier.signResponseBody(json);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Signature", responseSig)
                .body(json);
    }

    private <T> T parseAndValidate(String rawBody, Class<T> clazz) throws Exception {
        T obj;
        try {
            obj = objectMapper.readValue(rawBody, clazz);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payload JSON invalido: " + ex.getMessage());
        }
        Set<ConstraintViolation<T>> violations = validator.validate(obj);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .collect(Collectors.joining("; "));
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Erro de validacao: " + details);
        }
        return obj;
    }
}
