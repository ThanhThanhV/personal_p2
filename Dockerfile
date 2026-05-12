FROM oci.xdp.vn/dev/jre:21
LABEL maintainer="zimji.official@gmail.com"
ADD build/libs/*.jar /ngs/app.jar
ADD build/resources/main/* /ngs/config/
RUN addgroup -S spring && adduser -S spring -G spring
USER spring:spring
ENTRYPOINT exec java $JAVA_OPTS -Djava.security.egd=file:/dev/./urandom -XX:+UseG1GC -Xmx512m -jar /ngs/app.jar
