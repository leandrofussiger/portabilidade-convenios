package com.portabilidade.central;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.portabilidade.central.model.CentralModels.*;
import com.portabilidade.central.security.HmacVerifier;
import com.portabilidade.central.service.CentralRegistryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CentralControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private HmacVerifier hmacVerifier;

    @Autowired
    private CentralRegistryService registryService;

    @BeforeEach
    void setUp() {
        registryService.resetState();
    }

    @Test
    void deveRejeitarRequisicaoSemAssinaturaHmac() throws Exception {
        String body = objectMapper.writeValueAsString(new AutorizacaoRequest("BEN-001", "CONV-INSS-01"));

        mockMvc.perform(post("/autorizacoes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("ASSINATURA_INVALIDA"));
    }

    @Test
    void deveGarantirIdempotenciaNaCentralEConfirmarAssincronoAtualizandoConta() throws Exception {
        registrarOptIn("BEN-001", "CONV-INSS-01");
        registryService.updateSimulatorConfig(new SimulatorConfig(SimulatorMode.NORMAL_CONFIRM, 150, 1, null));

        ContaRecebimento destino = new ContaRecebimento("341", "0001", "123456-7");
        OperacaoPortabilidadeRequest semAssinatura = new OperacaoPortabilidadeRequest(
                "BEN-001", List.of("PARC-001-01"), "NOVA_CREDORA_SA", destino, "placeholder");
        String assinaturaPayload = hmacVerifier.signOperacaoPayload(semAssinatura);
        OperacaoPortabilidadeRequest req = new OperacaoPortabilidadeRequest(
                "BEN-001", List.of("PARC-001-01"), "NOVA_CREDORA_SA", destino, assinaturaPayload);

        String body = objectMapper.writeValueAsString(req);
        String idempotencyKey = UUID.randomUUID().toString();
        String ts = Instant.now().toString();
        String headerSig = hmacVerifier.signHttpRequest("POST", "/operacoes-portabilidade", ts, body);

        MvcResult first = mockMvc.perform(post("/operacoes-portabilidade")
                        .header("Idempotency-Key", idempotencyKey)
                        .header("X-Timestamp", ts)
                        .header("X-Signature", headerSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(header().exists("X-Signature"))
                .andReturn();

        MvcResult second = mockMvc.perform(post("/operacoes-portabilidade")
                        .header("Idempotency-Key", idempotencyKey)
                        .header("X-Timestamp", ts)
                        .header("X-Signature", headerSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();

        ProtocoloResponse p1 = objectMapper.readValue(first.getResponse().getContentAsString(), ProtocoloResponse.class);
        ProtocoloResponse p2 = objectMapper.readValue(second.getResponse().getContentAsString(), ProtocoloResponse.class);
        assertThat(p1.protocolo()).isEqualTo(p2.protocolo());

        // Immediately polling returns 204 with Retry-After
        mockMvc.perform(get("/operacoes-portabilidade/" + p1.protocolo()))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Retry-After", "1"));

        Thread.sleep(220);

        // After delay returns 200 CONFIRMADA and updates account in agenda
        mockMvc.perform(get("/operacoes-portabilidade/" + p1.protocolo()))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Signature"))
                .andExpect(jsonPath("$.status").value("CONFIRMADA"));

        mockMvc.perform(get("/beneficiarios/BEN-001/agenda"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PORTADA"))
                .andExpect(jsonPath("$[0].contaRecebimento.banco").value("341"))
                .andExpect(jsonPath("$[0].contaRecebimento.conta").value("123456-7"));
    }

    @Test
    void deveCriarNovoBeneficiarioNoSimuladorEGerarAgendaElegivel() throws Exception {
        CriarBeneficiarioSimuladoRequest novoReq = new CriarBeneficiarioSimuladoRequest(
                "Roberto Almeida",
                "123.456.789-01",
                "CONV-INSS-01",
                "INSS - Aposentadoria",
                "BANCO_ANTIGO_SA",
                new ContaRecebimento("001", "2200", "33445-6"),
                3,
                new java.math.BigDecimal("550.00")
        );

        MvcResult created = mockMvc.perform(post("/simulador/beneficiarios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(novoReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.beneficiarioId").value("BEN-005"))
                .andExpect(jsonPath("$.cpfMascarado").value("***.456.789-**"))
                .andReturn();

        BeneficiarioCatalogo catalogo = objectMapper.readValue(created.getResponse().getContentAsString(), BeneficiarioCatalogo.class);
        registrarOptIn(catalogo.beneficiarioId(), catalogo.convenioId());

        mockMvc.perform(get("/beneficiarios/" + catalogo.beneficiarioId() + "/agenda"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].parcelaId").value("PARC-005-01"))
                .andExpect(jsonPath("$[0].status").value("ABERTA"))
                .andExpect(jsonPath("$[0].valor").value(550.00));
    }

    private void registrarOptIn(String beneficiarioId, String convenioId) throws Exception {
        String body = objectMapper.writeValueAsString(new AutorizacaoRequest(beneficiarioId, convenioId));
        String ts = Instant.now().toString();
        String sig = hmacVerifier.signHttpRequest("POST", "/autorizacoes", ts, body);

        mockMvc.perform(post("/autorizacoes")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }
}
