package com.portabilidade.plataforma.domain.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "autorizacoes")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AutorizacaoEntity {

    @Id
    private UUID id;

    @Column(name = "beneficiario_id", nullable = false, length = 64)
    private String beneficiarioId;

    @Column(name = "beneficiario_nome", nullable = false, length = 160)
    private String beneficiarioNome;

    @Column(name = "convenio_id", nullable = false, length = 64)
    private String convenioId;

    @Column(name = "central_autorizacao_id", nullable = false, unique = true, length = 80)
    private String centralAutorizacaoId;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    public AutorizacaoEntity(String beneficiarioId,
                             String beneficiarioNome,
                             String convenioId,
                             String centralAutorizacaoId,
                             String status,
                             Instant criadoEm) {
        this.id = UUID.randomUUID();
        this.beneficiarioId = beneficiarioId;
        this.beneficiarioNome = beneficiarioNome;
        this.convenioId = convenioId;
        this.centralAutorizacaoId = centralAutorizacaoId;
        this.status = status;
        this.criadoEm = criadoEm != null ? criadoEm : Instant.now();
    }
}
