FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --chown=10001:10001 target/otel-agent.jar otel-agent.jar
ENV OTEL_SERVICE_NAME=inventory-service
COPY --chown=10001:10001 target/inventory-service-*.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java","-javaagent:/app/otel-agent.jar","-jar","app.jar"]
