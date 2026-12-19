package com.portabilidade.plataforma.application.service;

import com.portabilidade.plataforma.domain.entity.OperacaoEventoEntity;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.enums.OrigemEvento;
import com.portabilidade.plataforma.domain.enums.TipoEventoOperacao;
import com.portabilidade.plataforma.repository.OperacaoEventoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditTrailService {

    private final OperacaoEventoRepository eventoRepository;

    public OperacaoEventoEntity registrar(UUID operacaoId,
                                          TipoEventoOperacao tipoEvento,
                                          OperacaoStatus statusAnterior,
                                          OperacaoStatus statusNovo,
                                          OrigemEvento origem,
                                          Integer httpStatus,
                                          String detalhe,
                                          String payloadResumo) {
        OperacaoEventoEntity evento = new OperacaoEventoEntity(
                operacaoId,
                tipoEvento,
                statusAnterior,
                statusNovo,
                origem,
                httpStatus,
                detalhe,
                truncate(payloadResumo, 2000)
        );
        OperacaoEventoEntity saved = eventoRepository.save(evento);
        log.info("[AUDIT] operacaoId={} evento={} transicao={}->{} origem={} httpStatus={}",
                operacaoId, tipoEvento, statusAnterior, statusNovo, origem, httpStatus);
        return saved;
    }

    public List<OperacaoEventoEntity> listarPorOperacao(UUID operacaoId) {
        return eventoRepository.findByOperacaoIdOrderByOcorridoEmAsc(operacaoId);
    }

    private String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen) + "...[truncado]";
    }
}
