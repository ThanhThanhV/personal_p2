package com.xdp.inv.config;

import io.swagger.v3.oas.models.servers.Server;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

@Configuration
@Slf4j
public class OpenApiConfig {

    @Bean
    public OpenApiCustomizer serverUrlCustomizer() {
        return openApi -> {
            try {
                RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
                if (attrs instanceof ServletRequestAttributes servletAttrs) {
                    HttpServletRequest request = servletAttrs.getRequest();

                    String forwardedPrefix = request.getHeader("X-Forwarded-Prefix");
                    log.info("---> OpenApiConfig.serverUrlCustomizer() ---> forwardedPrefix: {}", forwardedPrefix);

                    if (forwardedPrefix != null) {
                        // Chỉ dùng prefix, không cần host
                        // Swagger UI tự biết domain hiện tại
                        openApi.setServers(List.of(
                                new Server().url(forwardedPrefix).description("Gateway")
                        ));
                    } else {
                        openApi.setServers(List.of(new Server().url("/").description("Local")));
                    }
                }
            } catch (Exception ignored) {
            }
        };
    }

}