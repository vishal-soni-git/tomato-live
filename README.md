# Tomato Live

Spring Boot backend for order lifecycle, payment verification, asynchronous rider dispatch, and live tracking. MySQL is the source of truth, Redis GEO stores the latest rider position, and Kafka carries ready-order dispatch work. The HTTP request only persists state and publishes a work message; a Kafka consumer and recovery poller execute dispatch.

## Run locally

```bash
cp .env.example .env
# set MYSQL_PASSWORD to a local development password
# set EVAL_ENABLED=true only for the evaluation deployment
# set JWT_SECRET to a random value of at least 32 characters
# set WEBHOOK_SECRET=whsec_aiopen_r2_test for the evaluator

docker compose up --build
```

OpenAPI UI: `http://localhost:8080/docs` (JSON: `/v3/api-docs`). The evaluation actor endpoint is disabled unless `EVAL_ENABLED=true`. Database schema is initialized from `schema.sql`.

## Authentication and API

Protected endpoints require `Authorization: Bearer <JWT>`. Tokens are issued by the evaluation actor hook; a production identity provider should issue the same HS256 claims (`sub`, `role`, `exp`). Roles are `customer`, `restaurant`, `rider`, and `admin`.

- `POST /api/orders` — customer; requires `Idempotency-Key`; JSON `{ "restaurant_id": "...", "total": 18.50, "lat": 40.7, "lng": -74.0 }`.
- `POST /api/orders/{id}/status` — restaurant moves orders from `PLACED` to `ACCEPTED` and then `READY`; the assigned rider moves orders from `READY` to `PICKED_UP` and then `DELIVERED`; the owning customer may cancel while the order is `PLACED`. Payment must succeed before acceptance.
- `POST /api/riders/{id}/location` — rider ping `{ "lat": 40.7, "lng": -74.0 }`.
- `GET /api/riders/offers` and `POST /api/riders/{riderId}/offers/{offerId}/accept` — authenticated rider offer queue and atomic acceptance. A rider can accept only their own offers.
- `GET /api/orders/{id}` — order details; accessible only to the owning customer, associated restaurant, or assigned rider.
- `GET /api/orders/{id}/track` — customer SSE stream. Events named `tracking` include order status, latest rider position, and ETA estimate.
- `POST /api/support/ask` — authenticated customer order-tracking and delay assistance based on the requested order's actual status, tracking data, and event timeline. It reports likely workflow bottlenecks, not confirmed real-world causes.
- `POST /api/webhooks/payment` — signed payment provider callback using the `X-Payment-Signature` header.
- `POST /api/eval/actors` — evaluation-only fixture creation.

Webhook signature format: send the hexadecimal HMAC-SHA256 of the raw request body in the `X-Payment-Signature` header. The webhook secret is configured through `WEBHOOK_SECRET`. Duplicate event IDs are handled idempotently; reusing an event ID with different payment data is rejected.

Example evaluation fixture:

```json
{"riders":100,"restaurants":1,"customers":200,"near":{"lat":40.7,"lng":-74.0},"rider_capacity":2}
```

## Dispatch and concurrency

Dispatch queries riders in Redis GEO by distance, filters riders whose last ping is older than 60 seconds, and offers to one candidate for 30 seconds. Offer acceptance locks the rider row, verifies the live offer, then conditionally claims an unassigned READY order and checks capacity in the same MySQL transaction. Other offers are invalidated after success. Expired offers are advanced by a scheduled worker. A periodic recovery scan handles READY orders if a Kafka publication is delayed or unavailable. MySQL unique keys protect idempotency and offer identity.

## Configuration

See `.env.example`. Set `EVAL_ENABLED=true`, `WEBHOOK_SECRET=whsec_aiopen_r2_test`, and a unique `JWT_SECRET` on the evaluation deployment. `DISPATCH_RADIUS_KM` configures candidate radius. Never commit `.env` or production secrets.

## GitHub submission

This project is maintained in the existing GitHub repository. Keep commits feature-oriented and push the completed project from this checkout:

```bash
git add README.md Dockerfile docker-compose.yml .env.example pom.xml src
git commit -m "feat: implement Tomato Live dispatch backend"
git remote add origin https://github.com/<your-user>/tomato-live.git
git push -u origin main
```

Then set repository visibility to Public in GitHub settings and submit that single repository URL. Keep `.env` out of Git.
