package com.xdp.inv.config;

import io.swagger.v3.oas.models.servers.Server;
import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

@Configuration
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

                    String forwardedProto = request.getHeader("X-Forwarded-Proto");
                    String forwardedHost = request.getHeader("X-Forwarded-Host");
                    String forwardedPrefix = request.getHeader("X-Forwarded-Prefix");

                    if (forwardedHost != null && forwardedPrefix != null) {
                        // Qua gateway -> build full URL
                        String proto = forwardedProto != null ? forwardedProto : "https";
                        String serverUrl = proto + "://" + forwardedHost + forwardedPrefix;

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