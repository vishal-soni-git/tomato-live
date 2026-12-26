# Tomato Live — System Architecture

## 1. Overview

Tomato Live is a Spring Boot backend for food-order creation, asynchronous rider dispatch, live tracking, and payment webhook processing.

## 2. Technology Stack

- Java 17 and Spring Boot
- MySQL for persistent application data
- Redis for rider locations and GEO search
- Apache Kafka for asynchronous dispatch
- Spring Security and JWT
- Server-Sent Events (SSE)
- Docker Compose

## 3. Order Creation

1. Customer submits an order with an Idempotency-Key.
2. API validates the request and prevents duplicate creation.
3. Order is persisted in MySQL.
4. Ready-order dispatch is published asynchronously through Kafka.

## 4. Rider Dispatch

1. Kafka consumer processes ready-order events asynchronously.
2. Redis GEO finds nearby riders within the configured radius.
3. Riders must have a location update within the last 60 seconds and available capacity.
4. An offer is created with a 30-second expiry.
5. Expired offers can be retried with another eligible rider.
6. Database locking and transaction isolation protect rider capacity and offer acceptance from concurrent requests.

## 5. Location and Live Tracking

1. Riders submit location updates through the location API.
2. Redis stores location data with a 60-second TTL and maintains a GEO index.
3. Customers subscribe to order updates through Server-Sent Events.
4. Tracking updates are emitted every five seconds.
5. ETA is estimated using straight-line distance and an assumed average speed. It is not a guaranteed delivery time.

## 6. Payment Webhooks

1. The payment webhook receives the raw request body and signature header.
2. The server validates the timestamp and HMAC-SHA256 signature.
3. Duplicate webhook events are handled idempotently.
4. Payment amount is validated before the order is marked paid.

## 7. Customer Support

`POST /api/support/ask` uses order lookup and tracking tools to answer customer questions using stored order information.

The current implementation uses deterministic intent detection and order-stage classification. It does not integrate an external LLM. A confirmed delay requires a delivery promise or SLA; otherwise, the response is a stage-based assessment.

## 8. Security

- JWT authentication protects secured API routes.
- Role-based authorization separates customer, restaurant, rider, and admin access.
- Customers can access only their own orders and support information.
- Payment webhooks require a valid timestamped HMAC signature.
- Secrets are supplied through environment variables.

## 9. Local Infrastructure

Docker Compose runs the application with MySQL, Redis, and Kafka.

- Application: `http://localhost:8080`
- Swagger UI: `http://localhost:8080/docs`
- OpenAPI: `http://localhost:8080/v3/api-docs`
- MySQL: `localhost:3306`
- Redis: `localhost:6380`
- Kafka: `localhost:9092`

Use `.env.example` as the environment-variable reference. Keep actual credentials in `.env` and never commit secrets.

## 10. Testing and Performance Notes

Run automated tests with `mvn clean test`.

The test suite covers order and dispatch behavior, payment signatures, support responses, and tracking edge cases.

Local functional simulations completed:
- 300 order workflows over approximately two minutes.
- 200 rider-offer acceptances using 100 refreshed riders.

These are local functional simulations, not production benchmarks or proof of a 50,000-orders-per-day throughput target.

## 11. API Documentation

See [README.md](README.md) for API examples, authentication instructions, and local setup.
