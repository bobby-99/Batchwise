# Run Batchwise

## Local development

Use Docker Desktop with Linux containers. From the repository root in PowerShell run

```powershell
./infra/local.ps1
docker compose up --build -d
docker compose ps -a
curl.exe -fsS http://localhost:8080/actuator/health
```

The script generates eight independent random values in an ignored .env and refuses to overwrite it. On Linux or macOS with OpenSSL, replace the first command with

```sh
(umask 077; set -C; for k in PUBLISHER_PASSWORD CONSUMER_PASSWORD RABBIT_PASSWORD MIGRATOR_PASSWORD APP_PASSWORD AUTH_PASSWORD JWT_KEY DEMO_PASSWORD; do
  printf '%s=%s\n' "$k" "$(if [ "$k" = RABBIT_PASSWORD ]; then openssl rand -hex 32; else openssl rand -base64 32; fi)"
done > .env)
```

Set LOCAL_PORT before starting if 8080 is busy. PostgreSQL runs on the internal network. The db init script provisions separate login roles once. Flyway migrates as the owner. The one-shot seed container should exit 0. Use buyer@fake.test or seller@fake.test with DEMO_PASSWORD from .env. The seed creates one distributor, one pharmacy and 50 packs. It never resets existing balances or passwords. Retain .env with the persistent volume. Stop with `docker compose down`. Changing the file alone will not rotate database credentials.

Use GET /auth/csrf, preserve cookies, and copy the JSON token to X-XSRF-TOKEN on POST /auth/login. Send email and password as JSON. Pass the returned accessToken as a Bearer token. As buyer, GET /products and /distributors and POST /orders with a fresh Idempotency-Key and this sample body

```json
{"sellerId":"00000000-0000-4000-8000-000000000001","lines":[{"productId":"00000000-0000-4000-8000-000000000003","units":2}]}
```

Read /orders/{id} as seller to see the FEFO allocations. POST /orders/{id}/ship with an empty body and a new key. Repeating it with that key returns the saved outcome. Malformed requests return 400, hidden orders 404, unavailable stock or conflicting keys 409. A new refresh invalidates the previous access capability. Never automatically retry a refresh.

## Workers and demo

Compose runs RabbitMQ with its own volume. Enable DEMO_ENABLED=true only for an isolated demo instance. Use the same CSRF flow as login with POST /auth/demo/BUYER or /auth/demo/SELLER. POST /demo/reset with a demo access token archives the pair and requires fresh sign-in for both roles. The shared demo is rate limited to 20 session and reset requests per minute per instance.

For an existing local V4 database, run ./infra/local.ps1 -AddWorkers to append missing worker secrets. Run docker compose up -d db to refresh the container environment and wait until healthy. Then run the following once before starting the upgraded API. Preserve the old database volume.

    Get-Content infra/workers.sql | docker compose exec -T db psql -v ON_ERROR_STOP=1 -U postgres -d batchwise

For hosted upgrades provision these roles before deploying V8 or newer. Use infra/workers.sql with PUBLISHER_PASSWORD and CONSUMER_PASSWORD in the psql environment. Existing application and authentication credentials remain valid. On a fresh hosted database run infra/roles.sql once instead, with all four passwords available. Set BROKER_ENABLED=true and configure AMQP_URL, PUBLISHER_PASSWORD and CONSUMER_PASSWORD for hosted delivery. See [operations and replay](DECISIONS.md) for the free-tier budget, retry behaviour and recovery.

## Render and Neon

1. Create a dedicated Neon project and empty PostgreSQL database near the Render service. Use the direct endpoint. Keep credentials in the platform secret store. Generate distinct random credentials for bw_app, bw_auth, bw_publisher and bw_consumer. Do not grant these roles membership in the owner role or Neon administration roles.
2. Run `psql -X -v ON_ERROR_STOP=1 -f infra/roles.sql` once with the connection configured through PGHOST, PGDATABASE, PGUSER, PGPASSWORD and PGSSLMODE=verify-full. Set PGSSLROOTCERT to the trusted CA bundle path. Provide APP_PASSWORD, AUTH_PASSWORD, PUBLISHER_PASSWORD and CONSUMER_PASSWORD through the environment. Use a role with CREATEROLE. If managed role options are restricted, create ordinary LOGIN roles with defaults via SQL and confirm both rolsuper and rolbypassrls are false. The migration user needs ownership of its schema and tables. Keep public schema creation restricted.
3. Run the GitHub verify workflow. Connect the repository to Render and create a Blueprint from render.yaml. Set DB_URL to `jdbc:postgresql://<direct-host>:5432/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` for JVM trust store verification. Set MIGRATOR and MIGRATOR_PASSWORD to the dedicated migration credentials. Match APP_PASSWORD and AUTH_PASSWORD to the provisioned roles. Generate JWT_KEY with `openssl rand -base64 32`. Leave secure cookies enabled. Never reuse .env on the hosted service.
4. Check Flyway migration history, role guard startup and HTTPS GET /actuator/health returning 200 and UP. GET /orders without a token must return 401. No seed is automatically deployed. For a private demonstration only, set a separate random DEMO_PASSWORD and run infra/seed.sql through the same psql connection with pgcrypto available. Validate the example flow with separate cookie jars.
5. Check logs, memory and database connections under load. The container uses a 45% heap ceiling, Serial GC and bounded threads. Budget 12 application and 4 authentication connections per instance plus migration headroom. The sweep releases up to 100 overdue holds every ten seconds while running. A sleeping free service delays release until wake-up. Use an always-on service for predictable expiry. Deadline checks still block late shipment.
6. Before a schema change take a Neon restore point or branch and verify restore access. Roll back the image only against compatible schemas. Restore to a separate branch and validate before switching database endpoints if data recovery is needed. Never remove Flyway history.

The image packages main sources. CI executes the full test tree with Docker before building it. For real regulated use, move owner credentials to a separate migration job, configure ingress throttling and monitoring, review retention and audit controls, load-test the memory limit and arrange a security and compliance review.

References include the [Render Blueprint specification](https://render.com/docs/blueprint-spec), [Neon TLS guide](https://neon.com/docs/connect/connect-securely), [PostgreSQL row security](https://www.postgresql.org/docs/current/ddl-rowsecurity.html) and [Spring Security CSRF documentation](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html).
