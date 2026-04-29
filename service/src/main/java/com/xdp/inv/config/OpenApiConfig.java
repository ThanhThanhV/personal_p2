package com.xdp.inv.config;

import io.swagger.v3.oas.models.servers.Server;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

@Configuration
@Slf4j
public class OpenApiConfig {

    @Value("${server.port:8080}")
    private String serverPort;

    @Bean
    public OpenApiCustomizer serverUrlCustomizer() {
        return openApi -> {
            try {
                RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
                if (attrs instanceof ServletRequestAttributes servletAttrs) {
                    HttpServletRequest request = servletAttrs.getRequest();

                    String forwardedPrefix = request.getHeader("X-Forwarded-Prefix");

                    if (forwardedPrefix != null) {
                        // Lấy scheme + host trực tiếp từ request
                        String serverUrl = request.getScheme() + "://"
                                + request.getServerName() + ":"
                                + request.getServerPort()
                                + forwardedPrefix;

                        log.info("---> Server URL: {}", serverUrl);

                        openApi.setServers(List.of(
                                new Server().url(serverUrl).description("Gateway")
                        ));
                    } else {
                        // Local
                        openApi.setServers(List.of(
                                new Server().url("http://localhost:" + serverPort).description("Local")
                        ));
                    }
                }
            } catch (Exception ignored) {
            }
        };
    }
}