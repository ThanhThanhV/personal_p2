FROM registry.xdp.vn:5000/eclipse-temurin:21-jre-alpine
#COPY opentelemetry-javaagent.jar /opt/lib
# Download OpenTelemetry Java agent
#RUN wget https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v1.32.0/opentelemetry-javaagent.jar
#COPY src/main/resources/lib/opentelemetry-javaagent.jar opentelemetry-javaagent.jar
#COPY build/libs/service-1.0.0.jar app.jar
RUN addgroup -S spring && adduser -S spring -G spring
USER spring:spring

ENTRYPOINT ["java", "-javaagent:/opt/lib/opentelemetry-javaagent.jar", "-XX:+UseG1GC", "-Xmx512m", "-jar", "app.jar"]