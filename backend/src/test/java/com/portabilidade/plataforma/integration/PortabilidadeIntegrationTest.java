package com.portabilidade.plataforma.integration;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.portabilidade.plataforma.application.dto.ApiDtos.*;
import com.portabilidade.plataforma.application.service.AutorizacaoService;
import com.portabilidade.plataforma.application.service.PortabilidadeService;
import com.portabilidade.plataforma.application.service.PortabilityPollProcessor;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.enums.TipoEventoOperacao;
import com.portabilidade.plataforma.infrastructure.queue.InMemoryPollQueueAdapter;
import com.portabilidade.plataforma.infrastructure.queue.PollTaskMessage;
import com.portabilidade.plataforma.repository.AutorizacaoRepository;
import com.portabilidade.plataforma.repository.OperacaoPortabilidadeRepository;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class PortabilidadeIntegrationTest {

    private static WireMockServer wireMock;

    @Autowired
    private AutorizacaoService autorizacaoService;

    @Autowired
    private PortabilidadeService portabilidadeService;

    @Autowired
    private PortabilityPollProcessor pollProcessor;

    @Autowired
    private OperacaoPortabilidadeRepository operacaoRepository;

    @Autowired
    private AutorizacaoRepository autorizacaoRepository;

    @Autowired
    private InMemoryPollQueueAdapter inMemoryQueue;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeAll
    static void startWireMock() {
        wireMock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stopWireMock() {
        if (wireMock != null) {
            wireMock.stop();
        }
    }

    @DynamicPropertySource
    static void overrideProps(DynamicPropertyRegistry registry) {
        registry.add("portabilidade.central.base-url", () -> "http://localhost:" + wireMock.port());
    }

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
        inMemoryQueue.clearAll();
        circuitBreakerRegistry.circuitBreaker("centralConvenios").reset();
        stubCatalogoEOptIn("BEN-001", "CONV-INSS-01");
        stubAgendaAberta("BEN-001", "PARC-001-01", "CONV-INSS-01", 420.50);
        if (!autorizacaoService.possuiAutorizacaoAtiva("BEN-001")) {
            autorizacaoService.registrarAutorizacao(new CriarAutorizacaoRequest("BEN-001", "CONV-INSS-01"));
        }
    }

    @Test
    void deveGarantirIdempotenciaEmChamadasRepetidasEConcorrentesSemDuplicarNaCentral() throws Exception {
        String protocoloJson = "{\"protocolo\":\"PROT-IDEMP-100\"}";
        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse()
                        .withStatus(202)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-Signature", signResponse(protocoloJson))
                        .withBody(protocoloJson)));

        String idempotencyKey = "idem-" + UUID.randomUUID();
        CriarOperacaoRequest req = new CriarOperacaoRequest(
                "BEN-001",
                List.of("PARC-001-01"),
                new ContaRecebimentoDto("341", "0001", "123456-7")
        );

        // Dispara 5 chamadas simultaneas com a mesma Idempotency-Key
        ExecutorService pool = Executors.newFixedThreadPool(5);
        List<Callable<CriarOperacaoResult>> tasks = List.of(
                () -> portabilidadeService.iniciarPortabilidade(req, idempotencyKey),
                () -> portabilidadeService.iniciarPortabilidade(req, idempotencyKey),
                () -> portabilidadeService.iniciarPortabilidade(req, idempotencyKey),
                () -> portabilidadeService.iniciarPortabilidade(req, idempotencyKey),
                () -> portabilidadeService.iniciarPortabilidade(req, idempotencyKey)
        );

        List<Future<CriarOperacaoResult>> futures = pool.invokeAll(tasks);
        pool.shutdown();

        UUID expectedId = futures.get(0).get().operacao().id();
        for (Future<CriarOperacaoResult> f : futures) {
            assertThat(f.get().operacao().id()).isEqualTo(expectedId);
        }

        // Reenvio sequencial tambem retorna a mesma operacao com flag idempotentReplay=true
        CriarOperacaoResult replay = portabilidadeService.iniciarPortabilidade(req, idempotencyKey);
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.operacao().id()).isEqualTo(expectedId);

        // Central foi chamada EXATAMENTE 1 vez e com cabecalhos HMAC + Idempotency-Key
        wireMock.verify(1, postRequestedFor(urlEqualTo("/operacoes-portabilidade"))
                .withHeader("Idempotency-Key", equalTo(idempotencyKey))
                .withHeader("X-Signature", matching("[a-f0-9]{64}"))
                .withHeader("X-Timestamp", matching(".+")));
    }

    @Test
    void deveConfirmarAssincronamenteApos204RetryAfterAtualizarContaERegistrarTrilhaImutavel() {
        String protocolo = "PROT-ASYNC-" + UUID.randomUUID().toString().substring(0, 6);
        String protocoloJson = "{\"protocolo\":\"" + protocolo + "\"}";
        String confirmadaJson = "{\"status\":\"CONFIRMADA\",\"motivoRejeicao\":null}";

        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse()
                        .withStatus(202)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-Signature", signResponse(protocoloJson))
                        .withBody(protocoloJson)));

        wireMock.stubFor(get(urlEqualTo("/operacoes-portabilidade/" + protocolo))
                .inScenario("PollConfirm")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(204).withHeader("Retry-After", "1"))
                .willSetStateTo("READY"));

        wireMock.stubFor(get(urlEqualTo("/operacoes-portabilidade/" + protocolo))
                .inScenario("PollConfirm")
                .whenScenarioStateIs("READY")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-Signature", signResponse(confirmadaJson))
                        .withBody(confirmadaJson)));

        CriarOperacaoResult created = portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("260", "0001", "889900-1")),
                "idem-" + UUID.randomUUID()
        );
        UUID opId = created.operacao().id();
        assertThat(created.operacao().status()).isEqualTo(OperacaoStatus.PENDENTE_CONFIRMACAO);

        // Primeiro poll -> 204 Retry-After -> permanece PENDENTE_CONFIRMACAO
        pollProcessor.handlePollTask(new PollTaskMessage(opId, protocolo, 1));
        OperacaoDto afterFirstPoll = portabilidadeService.buscarOperacao(opId);
        assertThat(afterFirstPoll.status()).isEqualTo(OperacaoStatus.PENDENTE_CONFIRMACAO);
        assertThat(afterFirstPoll.pollAttempts()).isEqualTo(1);

        // Segundo poll -> 200 CONFIRMADA -> atualiza conta de recebimento
        pollProcessor.handlePollTask(new PollTaskMessage(opId, protocolo, 2));
        OperacaoDto finalOp = portabilidadeService.buscarOperacao(opId);
        assertThat(finalOp.status()).isEqualTo(OperacaoStatus.CONFIRMADA);
        assertThat(finalOp.contaAtualizadaEm()).isNotNull();
        assertThat(finalOp.parcelas()).allSatisfy(p -> {
            assertThat(p.contaRecebimentoAtualizada()).isTrue();
            assertThat(p.contaDestino().banco()).isEqualTo("260");
        });

        // Trilha de auditoria append-only preserva toda a sequencia sem sobrescrita
        List<OperacaoEventoDto> eventos = portabilidadeService.listarEventos(opId);
        assertThat(eventos).extracting(OperacaoEventoDto::tipoEvento).containsExactly(
                TipoEventoOperacao.OPERACAO_SOLICITADA,
                TipoEventoOperacao.SUBMETIDA_CENTRAL,
                TipoEventoOperacao.POLL_PENDENTE,
                TipoEventoOperacao.OPERACAO_CONFIRMADA,
                TipoEventoOperacao.CONTA_RECEBIMENTO_ATUALIZADA
        );
    }

    @Test
    void deveTratarRejeicaoAssincronaDaCentralSemAtualizarConta() {
        String protocolo = "PROT-REJ-" + UUID.randomUUID().toString().substring(0, 6);
        String protocoloJson = "{\"protocolo\":\"" + protocolo + "\"}";
        String rejeitadaJson = "{\"status\":\"REJEITADA\",\"motivoRejeicao\":\"Parcela bloqueada judicialmente\"}";

        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse()
                        .withStatus(202)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-Signature", signResponse(protocoloJson))
                        .withBody(protocoloJson)));

        wireMock.stubFor(get(urlEqualTo("/operacoes-portabilidade/" + protocolo))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-Signature", signResponse(rejeitadaJson))
                        .withBody(rejeitadaJson)));

        CriarOperacaoResult created = portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "554433-2")),
                "idem-" + UUID.randomUUID()
        );
        UUID opId = created.operacao().id();

        pollProcessor.handlePollTask(new PollTaskMessage(opId, protocolo, 1));

        OperacaoDto finalOp = portabilidadeService.buscarOperacao(opId);
        assertThat(finalOp.status()).isEqualTo(OperacaoStatus.REJEITADA);
        assertThat(finalOp.motivoRejeicao()).isEqualTo("Parcela bloqueada judicialmente");
        assertThat(finalOp.contaAtualizadaEm()).isNull();
        assertThat(finalOp.parcelas()).allSatisfy(p -> assertThat(p.contaRecebimentoAtualizada()).isFalse());
    }

    @Test
    void deveTratarIndisponibilidade503EPermitirRetentativaComMesmaIdempotencyKey() {
        String idempotencyKey = "idem-503-" + UUID.randomUUID();
        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse().withStatus(503).withBody("{\"mensagem\":\"Central fora do ar\"}")));

        CriarOperacaoResult failed = portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "112233-4")),
                idempotencyKey
        );

        assertThat(failed.operacao().status()).isEqualTo(OperacaoStatus.FALHA_INTEGRACAO);
        assertThat(failed.operacao().erroIntegracao()).contains("CENTRAL_INDISPONIVEL");

        // Central volta ao normal e usuario dispara retentativa controlada
        String protocoloJson = "{\"protocolo\":\"PROT-RECOVERED-1\"}";
        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse()
                        .withStatus(202)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-Signature", signResponse(protocoloJson))
                        .withBody(protocoloJson)));

        OperacaoDto retried = portabilidadeService.retentarOperacao(failed.operacao().id());
        assertThat(retried.status()).isEqualTo(OperacaoStatus.PENDENTE_CONFIRMACAO);
        assertThat(retried.protocoloCentral()).isEqualTo("PROT-RECOVERED-1");

        List<OperacaoEventoDto> eventos = portabilidadeService.listarEventos(failed.operacao().id());
        assertThat(eventos).extracting(OperacaoEventoDto::tipoEvento).contains(
                TipoEventoOperacao.OPERACAO_SOLICITADA,
                TipoEventoOperacao.FALHA_INTEGRACAO,
                TipoEventoOperacao.RETENTATIVA_INICIADA,
                TipoEventoOperacao.SUBMETIDA_CENTRAL
        );
    }

    @Test
    void deveTratarTimeoutERespostaMalformadaDaCentralExplicitamente() {
        // Cenario 1: Timeout (delay > readTimeoutMs de 600ms)
        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse().withStatus(202).withFixedDelay(1200).withBody("{\"protocolo\":\"LATE\"}")));

        CriarOperacaoResult timeoutOp = portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "101010-1")),
                "idem-timeout-" + UUID.randomUUID()
        );
        assertThat(timeoutOp.operacao().status()).isEqualTo(OperacaoStatus.FALHA_INTEGRACAO);
        assertThat(timeoutOp.operacao().erroIntegracao()).contains("CENTRAL_TIMEOUT");

        // Cenario 2: Payload JSON malformado
        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse()
                        .withStatus(202)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"protocolo_quebrado\":")));

        CriarOperacaoResult malformedOp = portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "202020-2")),
                "idem-malformed-" + UUID.randomUUID()
        );
        assertThat(malformedOp.operacao().status()).isEqualTo(OperacaoStatus.FALHA_INTEGRACAO);
        assertThat(malformedOp.operacao().erroIntegracao()).contains("RESPOSTA_MALFORMADA");
    }

    @Test
    void deveAbrirCircuitBreakerAposFalhasConsecutivasEFalharRapidoSemChamarCentral() {
        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse().withStatus(503).withBody("{\"mensagem\":\"Central fora do ar\"}")));

        // Cada operacao faz 2 tentativas (@Retry maxAttempts=2), portanto 2 operacoes geram 4 chamadas falhas (minimumNumberOfCalls=4)
        portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "303030-1")),
                "idem-cb-1-" + UUID.randomUUID()
        );
        portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "303030-1")),
                "idem-cb-2-" + UUID.randomUUID()
        );

        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("centralConvenios");
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        wireMock.verify(4, postRequestedFor(urlEqualTo("/operacoes-portabilidade")));

        // 3a operacao com o circuito ABERTO deve falhar rapido (CIRCUIT_BREAKER_ABERTO) SEM chamar a Central novamente!
        CriarOperacaoResult blocked = portabilidadeService.iniciarPortabilidade(
                new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "303030-1")),
                "idem-cb-3-" + UUID.randomUUID()
        );

        assertThat(blocked.operacao().status()).isEqualTo(OperacaoStatus.FALHA_INTEGRACAO);
        assertThat(blocked.operacao().erroIntegracao()).contains("CIRCUIT_BREAKER_ABERTO");
        wireMock.verify(4, postRequestedFor(urlEqualTo("/operacoes-portabilidade")));
    }

    @Test
    void deveManterCircuitBreakerFechadoQuandoCentralRetornarRejeicaoDeNegocio422() {
        wireMock.stubFor(post(urlEqualTo("/operacoes-portabilidade"))
                .willReturn(aResponse().withStatus(422).withBody("{\"mensagem\":\"Parcela inelegivel\"}")));

        for (int i = 0; i < 5; i++) {
            CriarOperacaoResult res = portabilidadeService.iniciarPortabilidade(
                    new CriarOperacaoRequest("BEN-001", List.of("PARC-001-01"), new ContaRecebimentoDto("341", "0001", "404040-1")),
                    "idem-422-" + i + "-" + UUID.randomUUID()
            );
            assertThat(res.operacao().status()).isEqualTo(OperacaoStatus.REJEITADA);
        }

        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("centralConvenios");
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    private void stubCatalogoEOptIn(String benId, String convId) {
        wireMock.stubFor(get(urlEqualTo("/beneficiarios"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("[{\"beneficiarioId\":\"" + benId + "\",\"nome\":\"Maria Teste\",\"cpfMascarado\":\"***.111.222-**\",\"convenioId\":\"" + convId + "\",\"orgaoPagador\":\"INSS\"}]")));

        wireMock.stubFor(post(urlEqualTo("/autorizacoes"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"autorizacaoId\":\"AUT-TEST-001\",\"beneficiarioId\":\"" + benId + "\",\"convenioId\":\"" + convId + "\",\"status\":\"ATIVA\",\"criadoEm\":\"2026-12-18T16:00:00Z\"}")));
    }

    private void stubAgendaAberta(String benId, String parcelaId, String convId, double valor) {
        wireMock.stubFor(get(urlEqualTo("/beneficiarios/" + benId + "/agenda"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("[{\"parcelaId\":\"" + parcelaId + "\",\"convenioId\":\"" + convId + "\",\"valor\":" + valor
                                + ",\"dataDesconto\":\"2027-02-10\",\"status\":\"ABERTA\",\"credorAtual\":\"BANCO_ORIGEM\",\"contaRecebimento\":{\"banco\":\"001\",\"agencia\":\"1234\",\"conta\":\"99887-1\"}}]")));
    }

    private String signResponse(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec("test-hmac-secret-2026".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
