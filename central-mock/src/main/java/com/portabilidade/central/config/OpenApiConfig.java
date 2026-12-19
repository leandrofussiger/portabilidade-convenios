package com.portabilidade.central.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI centralOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Central de Convênios (Mock) — API")
                        .version("1.0.0")
                        .description("Simulador independente da Central de Convênios de Desconto em Folha com validação HMAC-SHA256, idempotência, fluxo assíncrono (202/204 Retry-After) e controle de cenários de falha."));
    }
}
