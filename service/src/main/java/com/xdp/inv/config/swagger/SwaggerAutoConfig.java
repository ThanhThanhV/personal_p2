package com.xdp.inv.config.swagger;

import com.xdp.inv.config.ScmProperties;
import io.swagger.v3.oas.models.servers.Server;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

@Configuration
@RequiredArgsConstructor
public class SwaggerAutoConfig {

    private final ScmProperties scmProperties;
    private final SwaggerUiConfigProperties swaggerUiConfig;

    @PostConstruct
    public void init() {
        String prefix = scmProperties.getGatewayPrefix();

        if (prefix != null && !prefix.isEmpty()) {
            swaggerUiConfig.setConfigUrl(prefix + "/v3/api-docs/swagger-config");
            swaggerUiConfig.setUrl(prefix + "/v3/api-docs");
        }
    }

    @Bean
    public OpenApiCustomizer serverUrlCustomizer() {
        return openApi -> {
            try {
                RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
                if (attrs instanceof ServletRequestAttributes servletAttrs) {
                    HttpServletRequest request = servletAttrs.getRequest();
                    String host = request.getHeader("Host");

                    boolean isLocal = host != null &&
                            (host.startsWith("localhost") ||
                                    host.startsWith("127.0.0.1"));

                    String prefix = scmProperties.getGatewayPrefix();

                    if (isLocal || prefix.isEmpty()) {
                        openApi.setServers(List.of(
                                new Server().url("/").description("Local")
                        ));
                    } else {
                        openApi.setServers(List.of(
                                new Server().url(prefix).description("Gateway")
                        ));
                    }
                }
            } catch (Exception ignored) {
            }
        };
    }

}