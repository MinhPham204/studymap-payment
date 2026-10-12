# Payment Service

Spring Boot 3.x microservice for MeMap platform monetization — credit accounts, subscriptions, and Stripe integration.

## Port
`8087` — context path `/payment`

## Tech Stack
- Spring Boot 3.x + Java 21
- MongoDB (database: `payment`, requires replica set for transactions)
- Redis (Caffeine + Redis dual-layer cache)
- RabbitMQ (event publishing)
- Stripe Java SDK
- Keycloak OAuth2 Resource Server

## Run locally

```bash
cp .env.example .env
# Fill in .env values
./mvnw spring-boot:run
```

## Test

```bash
./mvnw test
```

## Health

```
GET http://localhost:8087/payment/actuator/health
```

## Configuration

Copy `.env.example` to `.env` and fill in values. MongoDB must run as a replica set for credit transaction atomicity.
# payment-service
