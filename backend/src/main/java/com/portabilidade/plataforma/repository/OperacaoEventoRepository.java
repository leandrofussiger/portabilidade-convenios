package com.portabilidade.plataforma.repository;

import com.portabilidade.plataforma.domain.entity.OperacaoEventoEntity;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Repositorio deliberadamente restrito a insercao e leitura (append-only).
 * Nao expoe operacoes de delete ou update em massa para garantir integridade da auditoria.
 */
public interface OperacaoEventoRepository extends Repository<OperacaoEventoEntity, UUID> {

    OperacaoEventoEntity save(OperacaoEventoEntity evento);

    List<OperacaoEventoEntity> findByOperacaoIdOrderByOcorridoEmAsc(UUID operacaoId);

    long countByOperacaoId(UUID operacaoId);
}
