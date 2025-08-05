#!/bin/bash

echo "=== Running TaskCenter Native Image ==="
echo "[INFO] Starting native application..."
echo "[INFO] Profile: native"
echo "[INFO] Press Ctrl+C to stop"
echo ""

# Set environment variables
export SPRING_PROFILES_ACTIVE=native
export OTEL_EXPORTER_JAEGER_ENDPOINT=http://localhost:16686/api/traces
export OTEL_EXPORTER_PROMETHEUS_HOST=localhost
export OTEL_EXPORTER_PROMETHEUS_PORT=9090
export OTEL_RESOURCE_ATTRIBUTES="service.name=taskcenter-service-native"

# Run native image
./service/build/native/nativeCompile/taskcenter-service-native 