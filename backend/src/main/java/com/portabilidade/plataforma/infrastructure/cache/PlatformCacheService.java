package com.portabilidade.plataforma.infrastructure.cache;

import com.portabilidade.plataforma.application.dto.ApiDtos.OperacaoEventoDto;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.BeneficiarioCentral;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlatformCacheService {

    Optional<List<BeneficiarioCentral>> getBeneficiariosCatalogo();

    void putBeneficiariosCatalogo(List<BeneficiarioCentral> beneficiarios);

    void evictBeneficiariosCatalogo();

    Optional<List<OperacaoEventoDto>> getEventosTerminais(UUID operacaoId);

    void putEventosTerminais(UUID operacaoId, List<OperacaoEventoDto> eventos);
}
