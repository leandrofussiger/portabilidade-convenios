package com.portabilidade.plataforma.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.portabilidade.plataforma.application.dto.ApiDtos.OperacaoEventoDto;
import com.portabilidade.plataforma.domain.enums.OperacaoStatus;
import com.portabilidade.plataforma.domain.enums.OrigemEvento;
import com.portabilidade.plataforma.domain.enums.TipoEventoOperacao;
import com.portabilidade.plataforma.infrastructure.cache.RedisPlatformCacheService;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.BeneficiarioCentral;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RedisPlatformCacheServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private ObjectMapper objectMapper;
    private RedisPlatformCacheService cacheService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        cacheService = new RedisPlatformCacheService(redisTemplate, objectMapper);
    }

    @Test
    void deveArmazenarLerEInvalidarCacheDeBeneficiarios() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        List<BeneficiarioCentral> lista = List.of(
                new BeneficiarioCentral("BEN-001", "Maria", "***.111.222-**", "CONV-INSS-01", "INSS")
        );
        String json = objectMapper.writeValueAsString(lista);

        cacheService.putBeneficiariosCatalogo(lista);
        verify(valueOperations).set(eq("portabilidade:cache:beneficiarios"), eq(json), eq(Duration.ofSeconds(60)));

        when(valueOperations.get("portabilidade:cache:beneficiarios")).thenReturn(json);
        Optional<List<BeneficiarioCentral>> hit = cacheService.getBeneficiariosCatalogo();
        assertThat(hit).isPresent();
        assertThat(hit.get()).hasSize(1);
        assertThat(hit.get().get(0).beneficiarioId()).isEqualTo("BEN-001");

        cacheService.evictBeneficiariosCatalogo();
        verify(redisTemplate).delete("portabilidade:cache:beneficiarios");
    }

    @Test
    void deveArmazenarELerTrilhaDeEventosTerminaisNoRedis() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        UUID opId = UUID.randomUUID();
        List<OperacaoEventoDto> eventos = List.of(
                new OperacaoEventoDto(
                        UUID.randomUUID(),
                        opId,
                        TipoEventoOperacao.OPERACAO_CONFIRMADA,
                        OperacaoStatus.PENDENTE_CONFIRMACAO,
                        OperacaoStatus.CONFIRMADA,
                        OrigemEvento.CENTRAL_CONVENIOS,
                        200,
                        "Confirmada",
                        "{}",
                        Instant.now()
                )
        );
        String json = objectMapper.writeValueAsString(eventos);

        cacheService.putEventosTerminais(opId, eventos);
        verify(valueOperations).set(eq("portabilidade:cache:eventos:" + opId), eq(json), eq(Duration.ofMinutes(10)));

        when(valueOperations.get("portabilidade:cache:eventos:" + opId)).thenReturn(json);
        Optional<List<OperacaoEventoDto>> hit = cacheService.getEventosTerminais(opId);
        assertThat(hit).isPresent();
        assertThat(hit.get().get(0).tipoEvento()).isEqualTo(TipoEventoOperacao.OPERACAO_CONFIRMADA);
    }

    @Test
    void deveDegradarGraciosamenteQuandoRedisFalhar() {
        when(redisTemplate.opsForValue()).thenThrow(new RuntimeException("Redis timeout"));

        assertThat(cacheService.getBeneficiariosCatalogo()).isEmpty();
        assertThat(cacheService.getEventosTerminais(UUID.randomUUID())).isEmpty();
    }
}
