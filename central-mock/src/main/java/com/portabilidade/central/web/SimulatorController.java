package com.portabilidade.central.web;

import com.portabilidade.central.model.CentralModels.BeneficiarioCatalogo;
import com.portabilidade.central.model.CentralModels.CriarBeneficiarioSimuladoRequest;
import com.portabilidade.central.model.CentralModels.SimulatorConfig;
import com.portabilidade.central.service.CentralRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/simulador")
@RequiredArgsConstructor
@Tag(name = "Simulador de Cenários", description = "Controle de cenários determinísticos e cadastro de novos beneficiários simulados")
public class SimulatorController {

    private final CentralRegistryService registryService;

    @Operation(summary = "Obter configuração atual do simulador")
    @GetMapping("/config")
    public SimulatorConfig getConfig() {
        return registryService.getSimulatorConfig();
    }

    @Operation(summary = "Alterar cenário de comportamento da Central")
    @PutMapping("/config")
    public SimulatorConfig updateConfig(@Valid @RequestBody SimulatorConfig config) {
        return registryService.updateSimulatorConfig(config);
    }

    @Operation(summary = "Cadastrar novo beneficiário e gerar agenda de parcelas futuras elegíveis")
    @PostMapping("/beneficiarios")
    public ResponseEntity<BeneficiarioCatalogo> criarBeneficiario(@Valid @RequestBody CriarBeneficiarioSimuladoRequest request) {
        BeneficiarioCatalogo criado = registryService.criarBeneficiarioSimulado(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(criado);
    }

    @Operation(summary = "Resetar estado e dados iniciais (seed) da Central")
    @PostMapping("/reset")
    public ResponseEntity<SimulatorConfig> reset() {
        registryService.resetState();
        return ResponseEntity.ok(registryService.getSimulatorConfig());
    }
}
