package com.portabilidade.plataforma.repository;

import com.portabilidade.plataforma.domain.entity.AutorizacaoEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AutorizacaoRepository extends JpaRepository<AutorizacaoEntity, UUID> {

    Optional<AutorizacaoEntity> findFirstByBeneficiarioIdAndStatusOrderByCriadoEmDesc(String beneficiarioId, String status);

    Optional<AutorizacaoEntity> findByCentralAutorizacaoId(String centralAutorizacaoId);

    List<AutorizacaoEntity> findAllByOrderByCriadoEmDesc();
}
