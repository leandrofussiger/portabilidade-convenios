package com.portabilidade.plataforma.repository;

import com.portabilidade.plataforma.domain.entity.OperacaoPortabilidadeEntity;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OperacaoPortabilidadeRepository extends JpaRepository<OperacaoPortabilidadeEntity, UUID> {

    Optional<OperacaoPortabilidadeEntity> findByIdempotencyKey(String idempotencyKey);

    List<OperacaoPortabilidadeEntity> findAllByOrderByCriadoEmDesc();

    List<OperacaoPortabilidadeEntity> findByStatusAndAtualizadoEmBefore(OperacaoStatus status, Instant cutoff);
}
