[Live API health](https://batchwise-9u5i.onrender.com/actuator/health) · [Verification runs](https://github.com/bobby-99/Batchwise/actions)

# Batchwise

A distributor has 50 packs left. Twenty pharmacies each want five. Who gets stock, what happens on retry, and where does every pack go if the batch is recalled?

![Batchwise shelf-life timeline](docs/screenshots/overview.png)

| Partial fulfilment | Recall tracing |
| --- | --- |
| ![Sample order](docs/screenshots/order.png) | ![Recipients in dark mode](docs/screenshots/recall-dark.png) |

**60-second walkthrough** · Video slot reserved for the recorded order, partial dispatch and recall.

## Four guarantees

In a disposable local environment open **Try to break it**, run a check and expand the HTTP exchanges. Each check begins with a new supplier, two pharmacies and 50 units. Only fake data is used.

| Guarantee | Executable evidence | Decision |
| --- | --- | --- |
| Ten five-unit reservations succeed in the 20-way browser race. | [lastFifty, 100 concurrent one-unit requests](backend/src/test/java/com/batchwise/ProcurementTest.java#L379) | [FEFO locking](docs/DECISIONS.md#reservation) |
| Replaying a command creates one order. | [retries](backend/src/test/java/com/batchwise/ProcurementTest.java#L389) | [Request keys](docs/DECISIONS.md#retries) |
| Another pharmacy cannot retrieve or change the order. | [foreignCommandsDeniedInSql](backend/src/test/java/com/batchwise/ProcurementTest.java#L337) | [Tenant checks](docs/DECISIONS.md#tenant-isolation) |
| A racing recall blocks derived stock and preserves every recipient. | [recallRaces](backend/src/test/java/com/batchwise/ProcurementTest.java#L195) | [Source locks](docs/DECISIONS.md#recall-tracing) |

## Architecture

```mermaid
flowchart LR
  Browser[React + TanStack Query] --> Pages[Cloudflare Pages Function]
  Pages -->|HTTPS| API[Render · Spring Boot]
  API -->|transaction + RLS| PG[(Neon PostgreSQL)]
  PG -->|committed outbox| Publisher[Relay]
  Publisher -->|confirmed| MQ[RabbitMQ]
  MQ --> Consumer[Notification consumer]
  Consumer -->|unique event ID| PG
```

PostgreSQL owns stock. Dispatch locks the order before its lots, so two packers cannot spend the same hold. After first dispatch, the remainder needs explicit closure. The outbox survives broker outages and app sleep, with slower delivery under a free-tier rate budget. See [decisions and replay](docs/DECISIONS.md), [model](docs/PLAN.md), [authorisation](docs/AUTHORIZATION.md), [OpenAPI](docs/openapi.yaml) and [local k6 results](docs/LOAD.md).

## Reproduce

With Java 21, Maven 3.9+, Node 24 and Docker running, from the repository root run

```sh
mvn -f backend/pom.xml clean verify
cd frontend
npm ci
npm run types
npx playwright install chromium
npm test
```

On Windows the test runner uses installed Chrome. The browser suite reserves ports 5178 and 18084 and removes its temporary Compose volumes. See [interactive local setup and deployment](docs/DEPLOY.md) for manual testing.

## Limitations

This portfolio project uses synthetic records. The public examples are labelled fixtures. Hosted demo sessions and live checks are off. Pages and hosted message delivery require account configuration. The API can sleep, delaying expiry cleanup and notifications. Reviewer runs stop at their storage budget. Rate limiting is per instance. Organisation setup and catalogue maintenance are operator tasks. No returns or credit notes. No claim of regulatory validation.
