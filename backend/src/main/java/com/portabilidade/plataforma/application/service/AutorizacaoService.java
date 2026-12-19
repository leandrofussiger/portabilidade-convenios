package com.portabilidade.plataforma.application.service;

import com.portabilidade.plataforma.application.dto.ApiDtos.AutorizacaoDto;
import com.portabilidade.plataforma.application.dto.ApiDtos.BeneficiarioResumoDto;
import com.portabilidade.plataforma.application.dto.ApiDtos.CriarAutorizacaoRequest;
import com.portabilidade.plataforma.domain.entity.AutorizacaoEntity;
import com.portabilidade.plataforma.infrastructure.cache.PlatformCacheService;
import com.portabilidade.plataforma.infrastructure.central.CentralConveniosClient;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.AutorizacaoCentralResponse;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.BeneficiarioCentral;
import com.portabilidade.plataforma.repository.AutorizacaoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AutorizacaoService {

    private final AutorizacaoRepository autorizacaoRepository;
    private final CentralConveniosClient centralClient;
    private final PlatformCacheService cacheService;

    public List<BeneficiarioResumoDto> listarBeneficiariosComOptIn() {
        List<BeneficiarioCentral> catalogo = obterCatalogoBeneficiarios();
        Map<String, AutorizacaoEntity> ativas = autorizacaoRepository.findAllByOrderByCriadoEmDesc().stream()
                .filter(a -> "ATIVA".equalsIgnoreCase(a.getStatus()))
                .collect(Collectors.toMap(AutorizacaoEntity::getBeneficiarioId, Function.identity(), (a, b) -> a));

        return catalogo.stream()
                .map(b -> {
                    AutorizacaoEntity aut = ativas.get(b.beneficiarioId());
                    return new BeneficiarioResumoDto(
                            b.beneficiarioId(),
                            b.nome(),
                            b.cpfMascarado(),
                            b.convenioId(),
                            b.orgaoPagador(),
                            aut != null,
                            aut != null ? aut.getCentralAutorizacaoId() : null,
                            aut != null ? aut.getCriadoEm() : null
                    );
                })
                .toList();
    }

    public List<AutorizacaoDto> listarAutorizacoes() {
        return autorizacaoRepository.findAllByOrderByCriadoEmDesc().stream()
                .map(this::toDto)
                .toList();
    }

    public AutorizacaoDto registrarAutorizacao(CriarAutorizacaoRequest request) {
        log.info("Iniciando registro de opt-in: beneficiario={} convenio={}", request.beneficiarioId(), request.convenioId());
        String nomeBeneficiario = resolverNomeBeneficiario(request.beneficiarioId());
        AutorizacaoCentralResponse centralResp = centralClient.registrarAutorizacao(
                request.beneficiarioId(),
                request.convenioId()
        );
        AutorizacaoDto persisted = persistirAutorizacao(request, nomeBeneficiario, centralResp);
        log.info("Opt-in persistido localmente: id={} centralAutorizacaoId={} beneficiario={}",
                persisted.id(), persisted.centralAutorizacaoId(), persisted.beneficiarioId());
        return persisted;
    }

    @Transactional
    protected AutorizacaoDto persistirAutorizacao(CriarAutorizacaoRequest request,
                                                  String nomeBeneficiario,
                                                  AutorizacaoCentralResponse centralResp) {
        return autorizacaoRepository.findByCentralAutorizacaoId(centralResp.autorizacaoId())
                .map(this::toDto)
                .orElseGet(() -> {
                    AutorizacaoEntity entity = new AutorizacaoEntity(
                            request.beneficiarioId(),
                            nomeBeneficiario,
                            request.convenioId(),
                            centralResp.autorizacaoId(),
                            centralResp.status(),
                            centralResp.criadoEm()
                    );
                    return toDto(autorizacaoRepository.save(entity));
                });
    }

    public boolean possuiAutorizacaoAtiva(String beneficiarioId) {
        return autorizacaoRepository.findFirstByBeneficiarioIdAndStatusOrderByCriadoEmDesc(beneficiarioId, "ATIVA").isPresent();
    }

    public java.util.Optional<AutorizacaoEntity> buscarAutorizacaoAtiva(String beneficiarioId) {
        return autorizacaoRepository.findFirstByBeneficiarioIdAndStatusOrderByCriadoEmDesc(beneficiarioId, "ATIVA");
    }

    private List<BeneficiarioCentral> obterCatalogoBeneficiarios() {
        return cacheService.getBeneficiariosCatalogo().orElseGet(() -> {
            List<BeneficiarioCentral> fresh = centralClient.listarBeneficiarios();
            cacheService.putBeneficiariosCatalogo(fresh);
            return fresh;
        });
    }

    private String resolverNomeBeneficiario(String beneficiarioId) {
        try {
            return obterCatalogoBeneficiarios().stream()
                    .filter(b -> b.beneficiarioId().equals(beneficiarioId))
                    .map(BeneficiarioCentral::nome)
                    .findFirst()
                    .orElse("Beneficiario " + beneficiarioId);
        } catch (Exception ex) {
            return "Beneficiario " + beneficiarioId;
        }
    }

    private AutorizacaoDto toDto(AutorizacaoEntity entity) {
        return new AutorizacaoDto(
                entity.getId(),
                entity.getBeneficiarioId(),
                entity.getBeneficiarioNome(),
                entity.getConvenioId(),
                entity.getCentralAutorizacaoId(),
                entity.getStatus(),
                entity.getCriadoEm()
        );
    }
}
