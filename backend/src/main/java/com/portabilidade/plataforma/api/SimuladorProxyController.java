package com.portabilidade.plataforma.api;

import com.portabilidade.plataforma.application.dto.ApiDtos.BeneficiarioResumoDto;
import com.portabilidade.plataforma.application.dto.ApiDtos.CriarBeneficiarioRequest;
import com.portabilidade.plataforma.infrastructure.cache.PlatformCacheService;
import com.portabilidade.plataforma.infrastructure.central.CentralConveniosClient;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.BeneficiarioCentral;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.ContaRecebimentoCentral;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.CriarBeneficiarioCentralRequest;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.SimulatorConfigDto;
import com.portabilidade.plataforma.repository.AutorizacaoRepository;
import com.portabilidade.plataforma.repository.OperacaoPortabilidadeRepository;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/simulador")
@RequiredArgsConstructor
@Tag(name = "Simulador (Proxy)", description = "Controle dos cenários de simulação e cadastro de beneficiários na Central de Convênios")
public class SimuladorProxyController {

    private final CentralConveniosClient centralClient;
    private final PlatformCacheService cacheService;
    private final AutorizacaoRepository autorizacaoRepository;
    private final OperacaoPortabilidadeRepository operacaoRepository;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    @Operation(summary = "Obter configuração atual da Central Mock")
    @GetMapping("/config")
    public SimulatorConfigDto getConfig() {
        return centralClient.getSimulatorConfig();
    }

    @Operation(summary = "Atualizar cenário da Central Mock (NORMAL_CONFIRM, REJECT_ASYNC, TIMEOUT_REGISTER, UNAVAILABLE_503, etc.)")
    @PutMapping("/config")
    public SimulatorConfigDto updateConfig(@RequestBody SimulatorConfigDto config) {
        return centralClient.updateSimulatorConfig(config);
    }

    @Operation(summary = "Cadastrar novo beneficiário e agenda de parcelas futuras na Central Mock")
    @PostMapping("/beneficiarios")
    public ResponseEntity<BeneficiarioResumoDto> criarBeneficiario(@Valid @RequestBody CriarBeneficiarioRequest request) {
        BeneficiarioCentral criado = centralClient.criarBeneficiarioSimulado(new CriarBeneficiarioCentralRequest(
                request.nome(),
                request.cpf(),
                request.convenioId(),
                request.orgaoPagador(),
                request.credorAtual(),
                new ContaRecebimentoCentral(
                        request.contaOrigem().banco(),
                        request.contaOrigem().agencia(),
                        request.contaOrigem().conta()
                ),
                request.quantidadeParcelas(),
                request.valorParcela()
        ));

        cacheService.evictBeneficiariosCatalogo();

        BeneficiarioResumoDto dto = new BeneficiarioResumoDto(
                criado.beneficiarioId(),
                criado.nome(),
                criado.cpfMascarado(),
                criado.convenioId(),
                criado.orgaoPagador(),
                false,
                null,
                null
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    @Operation(summary = "Resetar dados iniciais da Central Mock")
    @PostMapping("/reset")
    public SimulatorConfigDto resetCentral() {
        SimulatorConfigDto config = centralClient.resetSimulator();
        cacheService.evictBeneficiariosCatalogo();
        return config;
    }

    @Operation(summary = "Resumo de registros locais na plataforma")
    @GetMapping("/resumo")
    public SimuladorResumo resumo() {
        return new SimuladorResumo(
                autorizacaoRepository.count(),
                operacaoRepository.count()
        );
    }

    @Operation(summary = "Consultar estado e métricas em tempo real do Circuit Breaker da Central")
    @GetMapping("/circuit-breaker")
    public CircuitBreakerStatusDto getCircuitBreakerStatus() {
        return toCircuitBreakerDto(circuitBreakerRegistry.circuitBreaker("centralConvenios"));
    }

    @Operation(summary = "Resetar manualmente o Circuit Breaker da Central para CLOSED")
    @PostMapping("/circuit-breaker/reset")
    public CircuitBreakerStatusDto resetCircuitBreaker() {
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("centralConvenios");
        cb.reset();
        return toCircuitBreakerDto(cb);
    }

    private CircuitBreakerStatusDto toCircuitBreakerDto(CircuitBreaker cb) {
        CircuitBreaker.Metrics m = cb.getMetrics();
        return new CircuitBreakerStatusDto(
                cb.getName(),
                cb.getState().name(),
                m.getFailureRate(),
                m.getNumberOfBufferedCalls(),
                m.getNumberOfFailedCalls(),
                m.getNumberOfNotPermittedCalls()
        );
    }

    public record SimuladorResumo(long totalAutorizacoes, long totalOperacoes) {
    }

    public record CircuitBreakerStatusDto(
            String name,
            String state,
            float failureRate,
            int bufferedCalls,
            int failedCalls,
            long notPermittedCalls
    ) {
    }
}
