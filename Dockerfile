# ========== Stage 1: Build jar ==========
FROM maven:3.9.11-amazoncorretto-21-al2023 AS builder
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests

# ========== Stage 2: Run jar ==========
FROM eclipse-temurin:21-jdk-alpine-3.22
WORKDIR /app
COPY --from=builder /app/target/*.jar payment-service.jar

EXPOSE 8087

ENTRYPOINT ["java","-jar","/app/payment-service.jar"]
