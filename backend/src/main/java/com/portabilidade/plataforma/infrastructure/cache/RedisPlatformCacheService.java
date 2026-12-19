package com.portabilidade.plataforma.infrastructure.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portabilidade.plataforma.application.dto.ApiDtos.OperacaoEventoDto;
import com.portabilidade.plataforma.infrastructure.central.CentralDtos.BeneficiarioCentral;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cache-Aside em Redis para leituras seguras:
 * 1) Catalogo de beneficiarios (TTL 60s + eviccao explicita ao cadastrar/resetar)
 * 2) Trilha de auditoria de operacoes em estado terminal CONFIRMADA/REJEITADA (dado imutavel, TTL 10 min)
 *
 * Em caso de falha do Redis, degrada graciosamente sem interromper o atendimento das requisicoes.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "portabilidade.async.queue-mode", havingValue = "redis", matchIfMissing = true)
public class RedisPlatformCacheService implements PlatformCacheService {

    static final String BENEFICIARIOS_KEY = "portabilidade:cache:beneficiarios";
    static final String EVENTOS_PREFIX = "portabilidade:cache:eventos:";
    static final Duration BENEFICIARIOS_TTL = Duration.ofSeconds(60);
    static final Duration EVENTOS_TERMINAIS_TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public Optional<List<BeneficiarioCentral>> getBeneficiariosCatalogo() {
        try {
            String raw = redisTemplate.opsForValue().get(BENEFICIARIOS_KEY);
            if (raw == null || raw.isBlank()) {
                log.info("[CACHE MISS] key={}", BENEFICIARIOS_KEY);
                return Optional.empty();
            }
            List<BeneficiarioCentral> list = objectMapper.readValue(raw, new TypeReference<>() {
            });
            log.info("[CACHE HIT] key={} itens={}", BENEFICIARIOS_KEY, list.size());
            return Optional.of(list);
        } catch (Exception ex) {
            log.warn("[CACHE FALLBACK] Falha ao ler {} no Redis: {}", BENEFICIARIOS_KEY, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void putBeneficiariosCatalogo(List<BeneficiarioCentral> beneficiarios) {
        try {
            String json = objectMapper.writeValueAsString(beneficiarios);
            redisTemplate.opsForValue().set(BENEFICIARIOS_KEY, json, BENEFICIARIOS_TTL);
            log.info("[CACHE PUT] key={} itens={} ttl={}s", BENEFICIARIOS_KEY, beneficiarios.size(), BENEFICIARIOS_TTL.toSeconds());
        } catch (Exception ex) {
            log.warn("[CACHE FALLBACK] Falha ao gravar {} no Redis: {}", BENEFICIARIOS_KEY, ex.getMessage());
        }
    }

    @Override
    public void evictBeneficiariosCatalogo() {
        try {
            redisTemplate.delete(BENEFICIARIOS_KEY);
            log.info("[CACHE EVICT] key={}", BENEFICIARIOS_KEY);
        } catch (Exception ex) {
            log.warn("[CACHE FALLBACK] Falha ao invalidar {} no Redis: {}", BENEFICIARIOS_KEY, ex.getMessage());
        }
    }

    @Override
    public Optional<List<OperacaoEventoDto>> getEventosTerminais(UUID operacaoId) {
        String key = EVENTOS_PREFIX + operacaoId;
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                log.info("[CACHE MISS] key={}", key);
                return Optional.empty();
            }
            List<OperacaoEventoDto> list = objectMapper.readValue(raw, new TypeReference<>() {
            });
            log.info("[CACHE HIT] key={} eventos={}", key, list.size());
            return Optional.of(list);
        } catch (Exception ex) {
            log.warn("[CACHE FALLBACK] Falha ao ler {} no Redis: {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void putEventosTerminais(UUID operacaoId, List<OperacaoEventoDto> eventos) {
        String key = EVENTOS_PREFIX + operacaoId;
        try {
            String json = objectMapper.writeValueAsString(eventos);
            redisTemplate.opsForValue().set(key, json, EVENTOS_TERMINAIS_TTL);
            log.info("[CACHE PUT] key={} eventos={} ttl={}s", key, eventos.size(), EVENTOS_TERMINAIS_TTL.toSeconds());
        } catch (Exception ex) {
            log.warn("[CACHE FALLBACK] Falha ao gravar {} no Redis: {}", key, ex.getMessage());
        }
    }
}
