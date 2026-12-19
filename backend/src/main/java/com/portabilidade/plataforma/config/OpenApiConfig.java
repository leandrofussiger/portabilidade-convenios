package com.portabilidade.plataforma.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI plataformaOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Plataforma de Portabilidade de Convênios — API")
                        .version("1.0.0")
                        .description("API da Nova Credora para captura de opt-in, consulta de agenda futura, registro idempotente de portabilidade com assinatura HMAC-SHA256, acompanhamento assíncrono via Redis Streams e trilha de auditoria imutável."));
    }
}
