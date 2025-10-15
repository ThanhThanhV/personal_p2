FROM oci.xdp.vn/dev/jre:21
COPY build/libs/service-1.0.0.jar app.jar
RUN addgroup -S spring && adduser -S spring -G spring
USER spring:spring
ENTRYPOINT ["java", "-javaagent:/opt/lib/opentelemetry-javaagent.jar", "-XX:+UseG1GC", "-Xmx512m", "-jar", "app.jar"]