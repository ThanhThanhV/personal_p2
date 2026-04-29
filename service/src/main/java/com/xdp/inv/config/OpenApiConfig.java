package com.xdp.inv.config;

import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Value("${springdoc.swagger-ui.url:/v3/api-docs}")
    private String swaggerUrl;

    @Value("${server.port:8080}")
    private String serverPort;

    @Bean
    public OpenApiCustomizer serverUrlCustomizer() {
        return openApi -> {
            String prefix = swaggerUrl.replace("/v3/api-docs", "");

            if (!prefix.isEmpty()) {
                openApi.setServers(List.of(
                        new Server().url(prefix).description("Gateway (Dev/Qas/Prod)"),
                        new Server().url("http://localhost:" + serverPort).description("Local")
                ));
            }
        };
    }
}