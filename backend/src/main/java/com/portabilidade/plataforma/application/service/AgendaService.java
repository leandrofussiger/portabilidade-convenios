package com.portabilidade.plataforma.application.service;

import com.portabilidade.plataforma.application.dto.ApiDtos.ContaRecebimentoDto;
import com.portabilidade.plataforma.application.dto.ApiDtos.ParcelaAgendaDto;
import com.portabilidade.plataforma.domain.entity.AutorizacaoEntity;
import com.portabilidade.plataforma.domain.exception.BusinessRuleException;
import com.portabilidade.plataforma.domain.exception.CentralIntegrationException;
import com.portabilidade.plataforma.infrastructure.central.CentralConveniosClient;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.ParcelaAgendaCentral;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgendaService {

    private final AutorizacaoService autorizacaoService;
    private final CentralConveniosClient centralClient;

    public List<ParcelaAgendaDto> consultarAgenda(String beneficiarioId) {
        AutorizacaoEntity autorizacao = autorizacaoService.buscarAutorizacaoAtiva(beneficiarioId)
                .orElseThrow(() -> new BusinessRuleException(
                        "OPT_IN_NAO_AUTORIZADO",
                        "Beneficiario " + beneficiarioId + " ainda nao possui autorizacao (opt-in) ativa na plataforma"
                ));

        List<ParcelaAgendaCentral> parcelas;
        try {
            parcelas = centralClient.consultarAgenda(beneficiarioId);
        } catch (CentralIntegrationException ex) {
            // Caso o simulador da Central (em memoria) tenha reiniciado mantendo o opt-in persistido no PostgreSQL/Supabase,
            // ressincronizamos a autorizacao automaticamente antes de tentar novamente.
            if (ex.getHttpStatus() != null && ex.getHttpStatus() == 403) {
                log.info("Ressincronizando opt-in na Central para beneficiario {} apos reinicio do mock", beneficiarioId);
                centralClient.registrarAutorizacao(beneficiarioId, autorizacao.getConvenioId());
                parcelas = centralClient.consultarAgenda(beneficiarioId);
            } else {
                throw ex;
            }
        }
        return parcelas.stream()
                .map(p -> new ParcelaAgendaDto(
                        p.parcelaId(),
                        p.convenioId(),
                        p.valor(),
                        p.dataDesconto(),
                        p.status(),
                        "ABERTA".equalsIgnoreCase(p.status()),
                        p.credorAtual(),
                        p.contaRecebimento() == null ? null : new ContaRecebimentoDto(
                                p.contaRecebimento().banco(),
                                p.contaRecebimento().agencia(),
                                p.contaRecebimento().conta()
                        )
                ))
                .toList();
    }
}
