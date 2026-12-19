package com.portabilidade.plataforma.api;

import com.portabilidade.plataforma.application.dto.ApiDtos.CriarOperacaoRequest;
import com.portabilidade.plataforma.application.dto.ApiDtos.CriarOperacaoResult;
import com.portabilidade.plataforma.application.dto.ApiDtos.OperacaoDto;
import com.portabilidade.plataforma.application.dto.ApiDtos.OperacaoEventoDto;
import com.portabilidade.plataforma.application.service.PortabilidadeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/operacoes")
@RequiredArgsConstructor
@Tag(name = "Operações de Portabilidade", description = "Registro idempotente, acompanhamento assíncrono, retentativa e trilha de auditoria")
public class OperacaoPortabilidadeController {

    private final PortabilidadeService portabilidadeService;

    @Operation(summary = "Listar todas as operações de portabilidade")
    @GetMapping
    public List<OperacaoDto> listarOperacoes() {
        return portabilidadeService.listarOperacoes();
    }

    @Operation(summary = "Buscar detalhes de uma operação por ID")
    @GetMapping("/{id}")
    public OperacaoDto buscarOperacao(@PathVariable UUID id) {
        return portabilidadeService.buscarOperacao(id);
    }

    @Operation(summary = "Listar trilha de auditoria imutável (append-only) de uma operação")
    @GetMapping("/{id}/eventos")
    public List<OperacaoEventoDto> listarEventos(@PathVariable UUID id) {
        return portabilidadeService.listarEventos(id);
    }

    @Operation(
            summary = "Iniciar operação de portabilidade de forma idempotente",
            description = "Exige cabeçalho Idempotency-Key. Assina payload com HMAC-SHA256, submete à Central e enfileira polling assíncrono no Redis Streams."
    )
    @PostMapping
    public ResponseEntity<OperacaoDto> criarOperacao(
            @Parameter(description = "Chave UUID única de idempotência", required = true, example = "550e8400-e29b-41d4-a716-446655440000")
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CriarOperacaoRequest request
    ) {
        CriarOperacaoResult result = portabilidadeService.iniciarPortabilidade(request, idempotencyKey);
        HttpStatus status = result.idempotentReplay() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status)
                .header("Idempotency-Key", result.operacao().idempotencyKey())
                .header("X-Idempotent-Replay", String.valueOf(result.idempotentReplay()))
                .body(result.operacao());
    }

    @Operation(summary = "Retentar operação em FALHA_INTEGRACAO", description = "Reutiliza o protocolo existente ou a mesma Idempotency-Key original")
    @PostMapping("/{id}/retentar")
    public ResponseEntity<OperacaoDto> retentarOperacao(@PathVariable UUID id) {
        OperacaoDto dto = portabilidadeService.retentarOperacao(id);
        return ResponseEntity.accepted().body(dto);
    }
}
