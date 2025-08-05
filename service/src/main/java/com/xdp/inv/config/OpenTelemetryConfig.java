package com.xdp.inv.config;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.exporter.jaeger.JaegerGrpcSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.semconv.ResourceAttributes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;

@Configuration
public class OpenTelemetryConfig {

    @Value("${otel.service.name:inventory}")
    private String serviceName;

    @Value("${otel.exporter.jaeger.endpoint:http://localhost:14250}")
    private String endpoint;

    @Bean
    @Profile("prod")
    public OpenTelemetry openTelemetryProd() {
        System.out.println("[OpenTelemetry] Initializing OpenTelemetry for production");
        return configureOpenTelemetry();
    }

    @Bean
    @Profile({"dev", "local", "test"})
    public OpenTelemetry openTelemetryNoop() {
        System.out.println("[OpenTelemetry] Skipping OpenTelemetry exporter for non-prod profile");
        return OpenTelemetry.noop();
    }

    private OpenTelemetry configureOpenTelemetry() {
        Resource resource = Resource.getDefault()
                .merge(Resource.create(Attributes.of(
                        ResourceAttributes.SERVICE_NAME, serviceName
                )));

        JaegerGrpcSpanExporter spanExporter = JaegerGrpcSpanExporter.builder()
                .setEndpoint(endpoint)
                .build();

        SdkTracerProvider sdkTracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(BatchSpanProcessor.builder(spanExporter).build())
                .setResource(resource)
                .build();

        return OpenTelemetrySdk.builder()
                .setTracerProvider(sdkTracerProvider)
                .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                .buildAndRegisterGlobal();
    }
}
