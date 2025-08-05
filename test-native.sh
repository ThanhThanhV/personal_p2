#!/bin/bash

echo "=== Testing Native Image (Standalone Mode) ==="
echo "[INFO] This will test native image without external dependencies"
echo "[INFO] Press Ctrl+C to stop after testing"
echo ""

# Set environment variables for standalone testing
export SPRING_PROFILES_ACTIVE=native
export DB_URL=jdbc:h2:mem:testdb
export REDIS_HOST=localhost
export REDIS_PORT=6379
export KAFKA_SERVERS=localhost:9092
export SERVER_PORT=8080

# Disable problematic features for testing
export SPRING_AUTOCONFIGURE_EXCLUDE="org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration"

echo "[INFO] Testing with environment:"
echo "  - Profile: $SPRING_PROFILES_ACTIVE"
echo "  - Database: H2 in-memory (for testing)"
echo "  - Redis: Disabled"
echo "  - Kafka: Disabled"
echo "  - Port: $SERVER_PORT"
echo ""

# Check if native image exists
if [[ ! -f "service/build/native/nativeCompile/taskcenter-service-native" ]]; then
    echo "[ERROR] Native image not found. Please build it first:"
    echo "  ./build-native.sh build-local"
    exit 1
fi

echo "[INFO] Starting native image test..."
echo "[INFO] Application should start much faster than JVM version"
echo ""

# Run with timeout for testing
timeout 60s ./service/build/native/nativeCompile/taskcenter-service-native

echo ""
echo "[INFO] Test completed. If you saw the startup banner and no fatal errors,"
echo "      then the native image is working correctly!" 