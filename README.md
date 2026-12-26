# Tomato Live

A Spring Boot backend for food-order lifecycle management, asynchronous rider dispatch, payment verification, and live order tracking.

## Tech Stack

- Java 17 and Spring Boot
- MySQL for persistent storage
- Redis GEO for nearby rider discovery and live locations
- Apache Kafka for asynchronous dispatch
- Server-Sent Events (SSE) for live tracking
- Docker Compose for local infrastructure

## Architecture

1. Customers create orders using an idempotency key.
2. Payments are verified through signed webhooks.
3. Restaurants accept orders and mark them READY.
4. Kafka processes asynchronous rider-dispatch jobs.
5. Redis GEO finds nearby riders.
6. Riders receive time-limited offers.
7. Expired offers are retried with other eligible riders.
8. Customers receive live tracking updates through SSE.

## Requirements

- Docker Engine
- Docker Compose plugin

## Run Locally

Clone the repository:

    git clone https://github.com/vishal-soni-git/tomato-live.git
    cd tomato-live

Create environment configuration:

    cp .env.example .env

Configure these variables in `.env`:

| Variable | Purpose |
|---|---|
| MYSQL_DATABASE | MySQL database name |
| MYSQL_PASSWORD | MySQL root password |
| EVAL_ENABLED | Enable evaluation actors |
| WEBHOOK_SECRET | Payment webhook signing secret |
| JWT_SECRET | Strong JWT signing secret (32+ characters) |
| DISPATCH_RADIUS_KM | Rider search radius; default 8 km |

For evaluation, enable `EVAL_ENABLED=true` and configure the webhook secret supplied by the assignment.

Start all services:

    docker compose up --build -d

Check services and application health:

    docker compose ps
    curl http://localhost:8080/actuator/health

Stop services:

    docker compose down

Docker volumes are retained by this command.

## API Documentation

- Swagger UI: http://localhost:8080/docs
- OpenAPI JSON: http://localhost:8080/v3/api-docs

## Authentication

Protected endpoints require:

    Authorization: Bearer <JWT>

Supported roles: CUSTOMER, RESTAURANT, RIDER, ADMIN.

## API Reference

### Create Evaluation Actors

    POST /api/eval/actors

Available when EVAL_ENABLED=true.

Example:

    {
      "riders": 100,
      "restaurants": 1,
      "customers": 200,
      "near": {"lat": 40.7, "lng": -74.0},
      "rider_capacity": 2
    }

Returns actor IDs and authentication tokens.

### Create Order

    POST /api/orders

Role: CUSTOMER

Header:

    Idempotency-Key: <unique-key>

Request:

    {
      "restaurantId": "restaurant-actor-id",
      "total": 149.50,
      "lat": 40.7,
      "lng": -74.0
    }

A new order returns HTTP 201. Repeated requests with the same idempotency key do not create duplicate orders.

### Get Order

    GET /api/orders/{orderId}

Accessible to the owning customer, associated restaurant, or assigned rider.

### Update Order Status

    POST /api/orders/{orderId}/status

Example:

    {"status": "ACCEPTED"}

Restaurant and rider actions are validated against order ownership and allowed state transitions. Payment must succeed before restaurant acceptance.

### Update Rider Location

    POST /api/riders/{riderId}/location

Role: RIDER

Request:

    {"lat": 40.7, "lng": -74.0}

Riders with location updates older than 60 seconds are considered offline for dispatch.

### Get Rider Offers

    GET /api/riders/{riderId}/offers

Role: RIDER

Response:

    {
      "offers": [
        {
          "offer_id": "offer-id",
          "order_id": "order-id"
        }
      ]
    }

A rider can access only their own offers.

### Accept Rider Offer

    POST /api/riders/{riderId}/offers/{offerId}/accept

Role: RIDER

The backend checks offer expiry, order availability, rider identity, and capacity before assignment.

### Live Order Tracking

    GET /api/orders/{orderId}/track

Role: CUSTOMER (order owner only)

Returns a text/event-stream response. Updates are sent every five seconds using the `tracking-update` event. The stream ends when the order is delivered or cancelled.

### Customer Support

    POST /api/support/ask

Role: CUSTOMER

Provides deterministic, tool-based order assistance using order details, tracking information, and event history. It can explain order status and likely workflow bottlenecks; it does not verify external real-world causes of delays.

## Payment Webhook

    POST /api/payments/webhook

Required header:

    X-Signature: t=<unix_timestamp>,v1=<hex_hmac_sha256>

Request body:

    {
      "id": "payment-event-id",
      "type": "payment.succeeded",
      "data": {
        "order_id": "order-id",
        "amount": 149.50
      }
    }

The signature is HMAC-SHA256 of:

    <timestamp>.<raw_request_body>

The timestamp must be fresh (within five minutes). Duplicate event IDs are handled idempotently, and payment amount is validated.

Legacy endpoint:

    POST /api/webhooks/payment

It uses the `X-Payment-Signature` header and legacy raw-body HMAC format.

## Dispatch and Concurrency

- Redis GEO is used to find nearby riders.
- Default rider search radius is 8 km.
- Riders without a location update in the last 60 seconds are excluded.
- Rider offers expire after 30 seconds.
- Expired offers can be retried with another eligible rider.
- Rider capacity is checked during offer creation and acceptance.
- Database row locking and transactions protect concurrent assignments.
- Competing offers are invalidated after successful assignment.
- Kafka handles asynchronous dispatch; a recovery scan helps process READY orders if dispatch publication is delayed.

## Run Tests

With Java 17, Maven, MySQL, Redis, and Kafka available:

    mvn clean test

The test suite includes application-context, payment signature, support-service, and dispatch concurrency tests.

## Security Notes

- Never commit `.env` or production secrets.
- Use a strong, unique JWT secret.
- Configure the payment webhook secret through `WEBHOOK_SECRET`.
- Enable evaluation actors only when required.
- Use HTTPS and secured infrastructure for public deployment.
- The supplied Docker Compose Kafka configuration is intended for local development.

## Project Status

Implemented workflows include order creation, idempotency, payment verification, asynchronous dispatch, rider location updates, offer acceptance, SSE tracking, and deterministic support assistance.

Local workflow and concurrency simulations have been performed. These are not a formal production benchmark and do not prove a specific daily throughput.

## Repository

https://github.com/vishal-soni-git/tomato-live
