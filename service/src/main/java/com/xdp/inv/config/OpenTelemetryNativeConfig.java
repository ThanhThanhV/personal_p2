package com.xdp.inv.config;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.exporter.jaeger.JaegerGrpcSpanExporter;
import io.opentelemetry.exporter.otlp.trace.OtlpGrpcSpanExporter;
import io.opentelemetry.exporter.otlp.metrics.OtlpGrpcMetricExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.metrics.export.PeriodicMetricReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Duration;

@Configuration
@Profile("native")
@ConditionalOnProperty(value = "otel.java.global-autoconfigure.enabled", havingValue = "true", matchIfMissing = true)
@Slf4j
public class OpenTelemetryNativeConfig {

    @Value("${spring.application.name:taskcenter-service-native}")
    private String serviceName;

    @Value("${otel.exporter.jaeger.endpoint:http://localhost:14250}")
    private String jaegerEndpoint;

    @Value("${otel.exporter.otlp.endpoint:http://localhost:4317}")
    private String otlpEndpoint;

    @Bean
    public Resource otelResource() {
        return Resource.getDefault()
                .merge(Resource.create(
                        Attributes.of(
                                AttributeKey.stringKey("service.name"), serviceName,
                                AttributeKey.stringKey("service.version"), "1.0.0",
                                AttributeKey.stringKey("deployment.environment"), "production"
                        )
                ));
    }

    @Bean
    public OpenTelemetry openTelemetry(Resource resource) {
        log.info("Configuring OpenTelemetry for native image with service name: {}", serviceName);

        // Configure trace exporters
        JaegerGrpcSpanExporter jaegerExporter = JaegerGrpcSpanExporter.builder()
                .setEndpoint(jaegerEndpoint)
                .setTimeout(Duration.ofSeconds(30))
                .build();

        OtlpGrpcSpanExporter otlpTraceExporter = OtlpGrpcSpanExporter.builder()
                .setEndpoint(otlpEndpoint)
                .setTimeout(Duration.ofSeconds(30))
                .build();

        // Configure tracer provider
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .setResource(resource)
                .addSpanProcessor(BatchSpanProcessor.builder(jaegerExporter)
                        .setMaxExportBatchSize(512)
                        .setScheduleDelay(Duration.ofSeconds(5))
                        .build())
                .addSpanProcessor(BatchSpanProcessor.builder(otlpTraceExporter)
                        .setMaxExportBatchSize(512)
                        .setScheduleDelay(Duration.ofSeconds(5))
                        .build())
                .build();

        // Configure metric exporters
        OtlpGrpcMetricExporter otlpMetricExporter = OtlpGrpcMetricExporter.builder()
                .setEndpoint(otlpEndpoint)
                .setTimeout(Duration.ofSeconds(30))
                .build();

        // Configure meter provider
        SdkMeterProvider meterProvider = SdkMeterProvider.builder()
                .setResource(resource)
                .registerMetricReader(PeriodicMetricReader.builder(otlpMetricExporter)
                        .setInterval(Duration.ofSeconds(10))
                        .build())
                .build();

        // Build OpenTelemetry SDK
        OpenTelemetrySdk openTelemetry = OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .setMeterProvider(meterProvider)
                .setPropagators(ContextPropagators.create(
                        W3CTraceContextPropagator.getInstance()
                ))
                .buildAndRegisterGlobal();

        log.info("OpenTelemetry configured successfully for native image");
        log.info("Jaeger endpoint: {}", jaegerEndpoint);
        log.info("OTLP endpoint: {}", otlpEndpoint);

        return openTelemetry;
    }
} 