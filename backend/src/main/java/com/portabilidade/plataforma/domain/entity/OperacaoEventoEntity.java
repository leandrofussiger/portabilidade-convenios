package com.portabilidade.plataforma.domain.entity;

import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.enums.OrigemEvento;
import com.portabilidade.plataforma.domain.enums.TipoEventoOperacao;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Entidade estritamente imutavel (append-only) para trilha de auditoria.
 * Utiliza apenas @Getter (nunca @Setter/@Data) e updatable=false para impedir sobrescrita.
 */
@Entity
@Table(name = "operacao_eventos")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OperacaoEventoEntity {

    @Id
    private UUID id;

    @Column(name = "operacao_id", nullable = false, updatable = false)
    private UUID operacaoId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_evento", nullable = false, updatable = false, length = 64)
    private TipoEventoOperacao tipoEvento;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_anterior", updatable = false, length = 40)
    private OperacaoStatus statusAnterior;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_novo", nullable = false, updatable = false, length = 40)
    private OperacaoStatus statusNovo;

    @Enumerated(EnumType.STRING)
    @Column(name = "origem", nullable = false, updatable = false, length = 40)
    private OrigemEvento origem;

    @Column(name = "http_status", updatable = false)
    private Integer httpStatus;

    @Column(name = "detalhe", nullable = false, updatable = false)
    private String detalhe;

    @Column(name = "payload_resumo", updatable = false)
    private String payloadResumo;

    @Column(name = "ocorrido_em", nullable = false, updatable = false)
    private Instant ocorridoEm;

    public OperacaoEventoEntity(UUID operacaoId,
                                TipoEventoOperacao tipoEvento,
                                OperacaoStatus statusAnterior,
                                OperacaoStatus statusNovo,
                                OrigemEvento origem,
                                Integer httpStatus,
                                String detalhe,
                                String payloadResumo) {
        this.id = UUID.randomUUID();
        this.operacaoId = operacaoId;
        this.tipoEvento = tipoEvento;
        this.statusAnterior = statusAnterior;
        this.statusNovo = statusNovo;
        this.origem = origem;
        this.httpStatus = httpStatus;
        this.detalhe = detalhe;
        this.payloadResumo = payloadResumo;
        this.ocorridoEm = Instant.now();
    }
}
