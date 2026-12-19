package com.portabilidade.plataforma.api;

import com.portabilidade.plataforma.application.dto.ApiDtos.ParcelaAgendaDto;
import com.portabilidade.plataforma.application.service.AgendaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/beneficiarios")
@RequiredArgsConstructor
@Tag(name = "Agenda de Descontos", description = "Consulta da agenda futura de descontos de beneficiários autorizados")
public class AgendaController {

    private final AgendaService agendaService;

    @Operation(summary = "Consultar agenda de descontos futuros do beneficiário", description = "Exige autorização (opt-in) ativa")
    @GetMapping("/{beneficiarioId}/agenda")
    public List<ParcelaAgendaDto> consultarAgenda(@PathVariable String beneficiarioId) {
        return agendaService.consultarAgenda(beneficiarioId);
    }
}
