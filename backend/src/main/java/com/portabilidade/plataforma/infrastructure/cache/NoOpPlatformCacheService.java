package com.portabilidade.plataforma.infrastructure.cache;

import com.portabilidade.plataforma.application.dto.ApiDtos.OperacaoEventoDto;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.BeneficiarioCentral;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "portabilidade.async.queue-mode", havingValue = "memory")
public class NoOpPlatformCacheService implements PlatformCacheService {

    @Override
    public Optional<List<BeneficiarioCentral>> getBeneficiariosCatalogo() {
        return Optional.empty();
    }

    @Override
    public void putBeneficiariosCatalogo(List<BeneficiarioCentral> beneficiarios) {
    }

    @Override
    public void evictBeneficiariosCatalogo() {
    }

    @Override
    public Optional<List<OperacaoEventoDto>> getEventosTerminais(UUID operacaoId) {
        return Optional.empty();
    }

    @Override
    public void putEventosTerminais(UUID operacaoId, List<OperacaoEventoDto> eventos) {
    }
}
