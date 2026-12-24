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
- `POST /api/orders/{id}/status` — restaurant moves to `ACCEPTED` then `READY`; rider moves `PICKED_UP` then `DELIVERED`; admin may cancel before pickup. Payment must succeed before acceptance.
- `POST /api/riders/{id}/location` — rider ping `{ "lat": 40.7, "lng": -74.0 }`.
- `GET /api/riders/{id}/offers` and `POST /api/riders/{id}/offers/{offerId}/accept` — rider offer queue and atomic acceptance.
- `GET /api/orders/{id}` — order details; only related actors/admin.
- `GET /api/orders/{id}/track` — customer SSE stream. Events named `tracking` include order status, latest rider position, and ETA estimate.
- `POST /api/support/ask` — authenticated customer grounded in their latest order. `GET /api/support/delays` — admin operational classification based on recorded order age, status, assignment, and last update; it reports workflow bottlenecks, not unobserved real-world causes.
- `POST /api/payments/webhook` — signed payment provider callback.
- `POST /api/eval/actors` — evaluation-only fixture creation.

Webhook signature format: `X-Signature: t=<unix>,v1=<hex>` where `v1=HMAC_SHA256(secret, "<t>.<raw request body>")`. Timestamps outside five minutes are rejected; event IDs are unique and replay safe.

Example evaluation fixture:

```json
{"riders":100,"restaurants":1,"customers":200,"near":{"lat":40.7,"lng":-74.0},"rider_capacity":2}
```

## Dispatch and concurrency

Dispatch queries riders in Redis GEO by distance, filters riders whose last ping is older than 60 seconds, and offers to one candidate for 30 seconds. Offer acceptance locks the rider row, verifies the live offer, then conditionally claims an unassigned READY order and checks capacity in the same MySQL transaction. Other offers are invalidated after success. Expired offers are advanced by a scheduled worker. A periodic recovery scan handles READY orders if a Kafka publication is delayed or unavailable. MySQL unique keys protect idempotency and offer identity.

## Configuration

See `.env.example`. Set `EVAL_ENABLED=true`, `WEBHOOK_SECRET=whsec_aiopen_r2_test`, and a unique `JWT_SECRET` on the evaluation deployment. `DISPATCH_RADIUS_KM` configures candidate radius. Never commit `.env` or production secrets.

## GitHub submission

Create one public repository after the brief unlocks, then push the project root. Keep commits feature-oriented (for example `feat: add order lifecycle`, `feat: add payment webhook`, `feat: add rider dispatch`). From this checkout:

```bash
git add README.md Dockerfile docker-compose.yml .env.example pom.xml src
git commit -m "feat: implement Tomato Live dispatch backend"
git remote add origin https://github.com/<your-user>/tomato-live.git
git push -u origin main
```

Then set repository visibility to Public in GitHub settings and submit that single repository URL. Keep `.env` out of Git.
