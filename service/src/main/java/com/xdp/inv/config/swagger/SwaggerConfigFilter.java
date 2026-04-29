package com.xdp.inv.config.swagger;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class SwaggerConfigFilter implements Filter {

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        String host = httpRequest.getHeader("Host");
        String requestURI = httpRequest.getRequestURI();

        boolean isLocal = host != null &&
                (host.startsWith("localhost") ||
                        host.startsWith("127.0.0.1"));

        if (isLocal && requestURI.contains("swagger-ui")) {
            chain.doFilter(new HttpServletRequestWrapper(httpRequest) {
                @Override
                public String getParameter(String name) {
                    if ("configUrl".equals(name)) {
                        return "/v3/api-docs/swagger-config";
                    }
                    return super.getParameter(name);
                }
            }, response);
            return;
        }

        chain.doFilter(request, response);
    }

}