# Multi-stage Dockerfile for EZ-PAY Backend (Java 21 + Spring Boot 3.4)
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

COPY pom.xml .
COPY .mvn .mvn
COPY mvnw .
COPY src src
RUN chmod +x mvnw && sed -i 's/\r$//' mvnw && ./mvnw -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

# Create non-root user for security
RUN addgroup -S ezpay && adduser -S ezpay -G ezpay
COPY --from=build /app/target/*.jar app.jar
RUN chown ezpay:ezpay app.jar
USER ezpay

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
