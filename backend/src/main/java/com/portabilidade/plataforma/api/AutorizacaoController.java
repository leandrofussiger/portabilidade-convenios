package com.portabilidade.plataforma.api;

import com.portabilidade.plataforma.application.dto.ApiDtos.AutorizacaoDto;
import com.portabilidade.plataforma.application.dto.ApiDtos.BeneficiarioResumoDto;
import com.portabilidade.plataforma.application.dto.ApiDtos.CriarAutorizacaoRequest;
import com.portabilidade.plataforma.application.service.AutorizacaoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Autorizações (Opt-in)", description = "Captura de autorização do beneficiário e catálogo de beneficiários")
public class AutorizacaoController {

    private final AutorizacaoService autorizacaoService;

    @Operation(summary = "Listar beneficiários disponíveis com status de opt-in")
    @GetMapping("/beneficiarios")
    public List<BeneficiarioResumoDto> listarBeneficiarios() {
        return autorizacaoService.listarBeneficiariosComOptIn();
    }

    @Operation(summary = "Listar autorizações (opt-in) registradas")
    @GetMapping("/autorizacoes")
    public List<AutorizacaoDto> listarAutorizacoes() {
        return autorizacaoService.listarAutorizacoes();
    }

    @Operation(summary = "Registrar autorização (opt-in) de um beneficiário junto à Central")
    @PostMapping("/autorizacoes")
    public ResponseEntity<AutorizacaoDto> registrarAutorizacao(@Valid @RequestBody CriarAutorizacaoRequest request) {
        AutorizacaoDto dto = autorizacaoService.registrarAutorizacao(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }
}
