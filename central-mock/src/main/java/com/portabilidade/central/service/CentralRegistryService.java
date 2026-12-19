package com.portabilidade.central.service;

import com.portabilidade.central.config.CentralProperties;
import com.portabilidade.central.model.CentralModels.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
public class CentralRegistryService {

    private final CentralProperties properties;

    private final Map<String, BeneficiarioCatalogo> beneficiarios = new ConcurrentHashMap<>();
    private final Map<String, AutorizacaoResponse> autorizacoesPorBeneficiario = new ConcurrentHashMap<>();
    private final Map<String, List<ParcelaMutable>> agendas = new ConcurrentHashMap<>();
    private final Map<String, String> idempotencyProtocolos = new ConcurrentHashMap<>();
    private final Map<String, OperacaoCentralState> operacoes = new ConcurrentHashMap<>();
    private final AtomicReference<SimulatorConfig> simulatorConfig = new AtomicReference<>();
    private final AtomicInteger nextBeneficiarioSeq = new AtomicInteger(5);

    public CentralRegistryService(CentralProperties properties) {
        this.properties = properties;
        resetState();
    }

    public synchronized void resetState() {
        beneficiarios.clear();
        autorizacoesPorBeneficiario.clear();
        agendas.clear();
        idempotencyProtocolos.clear();
        operacoes.clear();
        nextBeneficiarioSeq.set(5);

        simulatorConfig.set(new SimulatorConfig(
                SimulatorMode.NORMAL_CONFIRM,
                properties.defaultConfirmationDelayMs(),
                properties.defaultRetryAfterSeconds(),
                "Parcela bloqueada por averbacao judicial no convenio de origem"
        ));

        seedBeneficiariosEAgendas();
    }

    private void seedBeneficiariosEAgendas() {
        LocalDate baseDate = LocalDate.now().withDayOfMonth(10).plusMonths(1);

        registerSeed(
                new BeneficiarioCatalogo("BEN-001", "Maria Fernanda Silva", "***.412.890-**", "CONV-INSS-01", "INSS - Beneficio Aposentadoria"),
                List.of(
                        new ParcelaMutable("PARC-001-01", "CONV-INSS-01", new BigDecimal("420.50"), baseDate, ParcelaStatus.ABERTA, "BANCO_ORIGEM_SA", new ContaRecebimento("001", "1234", "99887-1")),
                        new ParcelaMutable("PARC-001-02", "CONV-INSS-01", new BigDecimal("420.50"), baseDate.plusMonths(1), ParcelaStatus.ABERTA, "BANCO_ORIGEM_SA", new ContaRecebimento("001", "1234", "99887-1")),
                        new ParcelaMutable("PARC-001-03", "CONV-INSS-01", new BigDecimal("420.50"), baseDate.plusMonths(2), ParcelaStatus.ABERTA, "BANCO_ORIGEM_SA", new ContaRecebimento("001", "1234", "99887-1")),
                        new ParcelaMutable("PARC-001-04", "CONV-INSS-01", new BigDecimal("420.50"), baseDate.minusMonths(1), ParcelaStatus.LIQUIDADA, "BANCO_ORIGEM_SA", new ContaRecebimento("001", "1234", "99887-1"))
                )
        );

        registerSeed(
                new BeneficiarioCatalogo("BEN-002", "Joao Carlos Pereira", "***.785.231-**", "CONV-SIAPE-02", "SIAPE - Servidor Federal"),
                List.of(
                        new ParcelaMutable("PARC-002-01", "CONV-SIAPE-02", new BigDecimal("890.00"), baseDate, ParcelaStatus.ABERTA, "CREDITO_FEDERAL_SA", new ContaRecebimento("104", "0512", "44120-9")),
                        new ParcelaMutable("PARC-002-02", "CONV-SIAPE-02", new BigDecimal("890.00"), baseDate.plusMonths(1), ParcelaStatus.ABERTA, "CREDITO_FEDERAL_SA", new ContaRecebimento("104", "0512", "44120-9")),
                        new ParcelaMutable("PARC-002-03", "CONV-SIAPE-02", new BigDecimal("890.00"), baseDate.plusMonths(2), ParcelaStatus.ABERTA, "CREDITO_FEDERAL_SA", new ContaRecebimento("104", "0512", "44120-9"))
                )
        );

        registerSeed(
                new BeneficiarioCatalogo("BEN-003", "Ana Beatriz Costa", "***.903.114-**", "CONV-ESTADUAL-03", "Governo Estadual - Folha Ativa"),
                List.of(
                        new ParcelaMutable("PARC-003-01", "CONV-ESTADUAL-03", new BigDecimal("615.75"), baseDate, ParcelaStatus.ABERTA, "FINANCEIRA_SUL_SA", new ContaRecebimento("237", "3011", "77542-0")),
                        new ParcelaMutable("PARC-003-02", "CONV-ESTADUAL-03", new BigDecimal("615.75"), baseDate.plusMonths(1), ParcelaStatus.ABERTA, "FINANCEIRA_SUL_SA", new ContaRecebimento("237", "3011", "77542-0")),
                        new ParcelaMutable("PARC-003-03", "CONV-ESTADUAL-03", new BigDecimal("615.75"), baseDate.plusMonths(2), ParcelaStatus.PORTADA, "OUTRA_CREDORA_SA", new ContaRecebimento("033", "0099", "10293-4"))
                )
        );

        registerSeed(
                new BeneficiarioCatalogo("BEN-004", "Carlos Eduardo Souza", "***.219.650-**", "CONV-INSS-01", "INSS - Pensao"),
                List.of(
                        new ParcelaMutable("PARC-004-01", "CONV-INSS-01", new BigDecimal("310.00"), baseDate, ParcelaStatus.ABERTA, "BANCO_ORIGEM_SA", new ContaRecebimento("001", "4410", "55109-2")),
                        new ParcelaMutable("PARC-004-02", "CONV-INSS-01", new BigDecimal("310.00"), baseDate.plusMonths(1), ParcelaStatus.ABERTA, "BANCO_ORIGEM_SA", new ContaRecebimento("001", "4410", "55109-2"))
                )
        );
    }

    private void registerSeed(BeneficiarioCatalogo catalogo, List<ParcelaMutable> parcelas) {
        beneficiarios.put(catalogo.beneficiarioId(), catalogo);
        agendas.put(catalogo.beneficiarioId(), new ArrayList<>(parcelas));
    }

    public List<BeneficiarioCatalogo> listarBeneficiarios() {
        return beneficiarios.values().stream()
                .sorted(Comparator.comparing(BeneficiarioCatalogo::beneficiarioId))
                .toList();
    }

    public synchronized BeneficiarioCatalogo criarBeneficiarioSimulado(CriarBeneficiarioSimuladoRequest request) {
        int seq = nextBeneficiarioSeq.getAndIncrement();
        String seqFormatted = String.format("%03d", seq);
        String beneficiarioId = "BEN-" + seqFormatted;
        String cpfMascarado = mascararCpf(request.cpf());

        BeneficiarioCatalogo novo = new BeneficiarioCatalogo(
                beneficiarioId,
                request.nome().trim(),
                cpfMascarado,
                request.convenioId().trim(),
                request.orgaoPagador().trim()
        );

        LocalDate baseDate = LocalDate.now().withDayOfMonth(10).plusMonths(1);
        List<ParcelaMutable> parcelas = new ArrayList<>();
        for (int i = 1; i <= request.quantidadeParcelas(); i++) {
            String parcelaId = String.format("PARC-%s-%02d", seqFormatted, i);
            parcelas.add(new ParcelaMutable(
                    parcelaId,
                    novo.convenioId(),
                    request.valorParcela(),
                    baseDate.plusMonths(i - 1L),
                    ParcelaStatus.ABERTA,
                    request.credorAtual().trim(),
                    request.contaOrigem()
            ));
        }

        registerSeed(novo, parcelas);
        log.info("Novo beneficiario criado no simulador da Central: beneficiarioId={} nome='{}' convenio={} parcelas={} valorParcela={}",
                beneficiarioId, novo.nome(), novo.convenioId(), parcelas.size(), request.valorParcela());
        return novo;
    }

    private String mascararCpf(String cpf) {
        String digits = cpf.replaceAll("\\D", "");
        if (digits.length() == 11) {
            return "***." + digits.substring(3, 6) + "." + digits.substring(6, 9) + "-**";
        }
        return "***.***.***-**";
    }

    public SimulatorConfig getSimulatorConfig() {
        return simulatorConfig.get();
    }

    public SimulatorConfig updateSimulatorConfig(SimulatorConfig newConfig) {
        long delay = Math.max(0, newConfig.confirmationDelayMs());
        int retryAfter = Math.max(1, newConfig.retryAfterSeconds());
        String reason = (newConfig.rejectReason() == null || newConfig.rejectReason().isBlank())
                ? "Parcela bloqueada por averbacao judicial no convenio de origem"
                : newConfig.rejectReason().trim();
        SimulatorConfig sanitized = new SimulatorConfig(newConfig.mode(), delay, retryAfter, reason);
        simulatorConfig.set(sanitized);
        log.info("Configuracao do simulador atualizada: mode={}, delayMs={}, retryAfter={}s",
                sanitized.mode(), sanitized.confirmationDelayMs(), sanitized.retryAfterSeconds());
        return sanitized;
    }

    public synchronized AutorizacaoResponse registrarAutorizacao(AutorizacaoRequest request) {
        if (!beneficiarios.containsKey(request.beneficiarioId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Beneficiario nao encontrado na Central: " + request.beneficiarioId());
        }

        AutorizacaoResponse existente = autorizacoesPorBeneficiario.get(request.beneficiarioId());
        if (existente != null && existente.convenioId().equals(request.convenioId())) {
            log.info("Opt-in ja existente retornado para beneficiario={} autorizacaoId={}",
                    request.beneficiarioId(), existente.autorizacaoId());
            return existente;
        }

        AutorizacaoResponse criada = new AutorizacaoResponse(
                "AUT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                request.beneficiarioId(),
                request.convenioId(),
                "ATIVA",
                Instant.now()
        );
        autorizacoesPorBeneficiario.put(request.beneficiarioId(), criada);
        log.info("Opt-in registrado na Central: beneficiario={} convenio={} autorizacaoId={}",
                criada.beneficiarioId(), criada.convenioId(), criada.autorizacaoId());
        return criada;
    }

    public synchronized List<ParcelaAgenda> consultarAgenda(String beneficiarioId) {
        if (!beneficiarios.containsKey(beneficiarioId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Beneficiario nao encontrado na Central: " + beneficiarioId);
        }
        if (!autorizacoesPorBeneficiario.containsKey(beneficiarioId)) {
            log.warn("Consulta de agenda negada (403): beneficiario={} sem opt-in ativo", beneficiarioId);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Beneficiario nao possui autorizacao (opt-in) ativa para consulta da agenda");
        }

        List<ParcelaAgenda> agenda = agendas.getOrDefault(beneficiarioId, List.of()).stream()
                .map(ParcelaMutable::toDto)
                .toList();
        log.info("Agenda consultada na Central: beneficiario={} parcelas={}", beneficiarioId, agenda.size());
        return agenda;
    }

    public synchronized ProtocoloResponse registrarOperacao(OperacaoPortabilidadeRequest request, String idempotencyKey) {
        SimulatorConfig config = simulatorConfig.get();

        // Check idempotency FIRST before creating anything new
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            String existingProtocol = idempotencyProtocolos.get(idempotencyKey);
            if (existingProtocol != null) {
                log.info("Idempotencia acionada na Central: idempotencyKey={} retornando protocolo existente={}",
                        idempotencyKey, existingProtocol);
                return new ProtocoloResponse(existingProtocol);
            }
        }

        if (config.mode() == SimulatorMode.UNAVAILABLE_503) {
            log.warn("Simulando indisponibilidade 503 no registro de portabilidade para beneficiario={}", request.beneficiarioId());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Central de Convenios temporariamente indisponivel (simulacao 503)");
        }

        if (config.mode() == SimulatorMode.TIMEOUT_REGISTER) {
            log.warn("Simulando timeout ({}ms) no registro de portabilidade para beneficiario={}",
                    properties.timeoutSimulationMs(), request.beneficiarioId());
            try {
                Thread.sleep(properties.timeoutSimulationMs());
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }

        if (!autorizacoesPorBeneficiario.containsKey(request.beneficiarioId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Beneficiario sem opt-in ativo na Central");
        }

        List<ParcelaMutable> agenda = agendas.get(request.beneficiarioId());
        if (agenda == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agenda do beneficiario nao encontrada");
        }

        List<ParcelaMutable> selecionadas = new ArrayList<>();
        for (String parcelaId : new LinkedHashSet<>(request.parcelas())) {
            ParcelaMutable parcela = agenda.stream()
                    .filter(p -> p.parcelaId.equals(parcelaId))
                    .findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Parcela nao encontrada na agenda: " + parcelaId));

            if (parcela.status != ParcelaStatus.ABERTA) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Parcela " + parcelaId + " nao esta elegivel para portabilidade (status atual: " + parcela.status + ")");
            }
            selecionadas.add(parcela);
        }

        for (ParcelaMutable parcela : selecionadas) {
            parcela.status = ParcelaStatus.EM_PORTABILIDADE;
        }

        String protocolo = "PROT-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        Instant now = Instant.now();
        Instant readyAt = now.plusMillis(config.confirmationDelayMs());

        OperacaoStatus targetOutcome = (config.mode() == SimulatorMode.REJECT_ASYNC)
                ? OperacaoStatus.REJEITADA
                : OperacaoStatus.CONFIRMADA;
        String motivo = targetOutcome == OperacaoStatus.REJEITADA ? config.rejectReason() : null;
        boolean failFirstPoll = config.mode() == SimulatorMode.TRANSIENT_POLL_ERROR_THEN_CONFIRM;

        OperacaoCentralState state = new OperacaoCentralState(
                protocolo,
                request.beneficiarioId(),
                selecionadas.stream().map(p -> p.parcelaId).toList(),
                request.credorCessionario(),
                request.contaRecebimento(),
                readyAt,
                targetOutcome,
                motivo,
                failFirstPoll
        );

        operacoes.put(protocolo, state);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            idempotencyProtocolos.put(idempotencyKey, protocolo);
        }

        log.info("Operacao aceita assincronamente na Central (202): protocolo={} beneficiario={} parcelas={} idempotencyKey={} destinoOutcome={} delayMs={}",
                protocolo, request.beneficiarioId(), state.parcelaIds, idempotencyKey, targetOutcome, config.confirmationDelayMs());

        return new ProtocoloResponse(protocolo);
    }

    public synchronized PollResult consultarStatus(String protocolo) {
        OperacaoCentralState state = operacoes.get(protocolo);
        if (state == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Protocolo nao encontrado na Central: " + protocolo);
        }

        SimulatorConfig config = simulatorConfig.get();
        if (config.mode() == SimulatorMode.UNAVAILABLE_503) {
            log.warn("Simulando indisponibilidade 503 na consulta de status para protocolo={}", protocolo);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Central indisponivel durante consulta de status (simulacao 503)");
        }

        int attempt = state.pollCount.incrementAndGet();
        if (state.failFirstPoll && attempt == 1) {
            log.warn("Simulando erro transitorio 503 no 1o poll para protocolo={}", protocolo);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Erro transitorio simulado na primeira consulta de status");
        }

        if (state.finalStatus != null) {
            log.info("Consulta de status (ja finalizado): protocolo={} status={}", protocolo, state.finalStatus);
            return PollResult.completed(new StatusOperacaoResponse(state.finalStatus, state.motivoRejeicao));
        }

        if (Instant.now().isBefore(state.readyAt)) {
            log.info("Consulta de status ainda PENDENTE (204 Retry-After={}s): protocolo={} pollAttempt={}",
                    config.retryAfterSeconds(), protocolo, attempt);
            return PollResult.pending(config.retryAfterSeconds());
        }

        // Finalize state and apply changes to agenda
        state.finalStatus = state.targetOutcome;
        List<ParcelaMutable> agenda = agendas.getOrDefault(state.beneficiarioId, List.of());

        for (ParcelaMutable parcela : agenda) {
            if (state.parcelaIds.contains(parcela.parcelaId)) {
                if (state.finalStatus == OperacaoStatus.CONFIRMADA) {
                    parcela.status = ParcelaStatus.PORTADA;
                    parcela.credorAtual = state.credorCessionario;
                    parcela.contaRecebimento = state.contaRecebimento;
                } else {
                    parcela.status = ParcelaStatus.ABERTA;
                }
            }
        }

        log.info("Operacao finalizada na Central: protocolo={} status={} beneficiario={} parcelas={} motivo={}",
                protocolo, state.finalStatus, state.beneficiarioId, state.parcelaIds, state.motivoRejeicao);
        return PollResult.completed(new StatusOperacaoResponse(state.finalStatus, state.motivoRejeicao));
    }

    public record PollResult(boolean pending, int retryAfterSeconds, StatusOperacaoResponse response) {
        public static PollResult pending(int retryAfterSeconds) {
            return new PollResult(true, retryAfterSeconds, null);
        }

        public static PollResult completed(StatusOperacaoResponse response) {
            return new PollResult(false, 0, response);
        }
    }

    private static class ParcelaMutable {
        final String parcelaId;
        final String convenioId;
        final BigDecimal valor;
        final LocalDate dataDesconto;
        ParcelaStatus status;
        String credorAtual;
        ContaRecebimento contaRecebimento;

        ParcelaMutable(String parcelaId, String convenioId, BigDecimal valor, LocalDate dataDesconto,
                       ParcelaStatus status, String credorAtual, ContaRecebimento contaRecebimento) {
            this.parcelaId = parcelaId;
            this.convenioId = convenioId;
            this.valor = valor;
            this.dataDesconto = dataDesconto;
            this.status = status;
            this.credorAtual = credorAtual;
            this.contaRecebimento = contaRecebimento;
        }

        ParcelaAgenda toDto() {
            return new ParcelaAgenda(parcelaId, convenioId, valor, dataDesconto, status, credorAtual, contaRecebimento);
        }
    }

    private static class OperacaoCentralState {
        final String protocolo;
        final String beneficiarioId;
        final List<String> parcelaIds;
        final String credorCessionario;
        final ContaRecebimento contaRecebimento;
        final Instant readyAt;
        final OperacaoStatus targetOutcome;
        final String motivoRejeicao;
        final boolean failFirstPoll;
        final AtomicInteger pollCount = new AtomicInteger(0);
        OperacaoStatus finalStatus;

        OperacaoCentralState(String protocolo, String beneficiarioId, List<String> parcelaIds,
                             String credorCessionario, ContaRecebimento contaRecebimento,
                             Instant readyAt, OperacaoStatus targetOutcome, String motivoRejeicao,
                             boolean failFirstPoll) {
            this.protocolo = protocolo;
            this.beneficiarioId = beneficiarioId;
            this.parcelaIds = parcelaIds;
            this.credorCessionario = credorCessionario;
            this.contaRecebimento = contaRecebimento;
            this.readyAt = readyAt;
            this.targetOutcome = targetOutcome;
            this.motivoRejeicao = motivoRejeicao;
            this.failFirstPoll = failFirstPoll;
        }
    }
}
