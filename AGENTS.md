# Batchwise engineering rules

Read docs/PLAN.md before changing a workflow. This portfolio project has no client and uses fake data only. Ask the project owner before deciding risky business rules. Record minor assumptions there. Keep commits small and runnable. Report unfinished work and actual test results. Never weaken, disable or skip a test for a green build. Never commit credentials, real data or placeholder implementations.

* Use Java 21, Spring Boot, constructor injection, JDBC and versioned Flyway migrations. Never edit a released migration. Keep HTTP contracts in docs/openapi.yaml.
* PostgreSQL alone determines stock. Use whole units (bigint), decimal money with explicit currency, UTC instants and Asia/Kolkata business dates. No floating point for quantity or price.
* Authenticate first. Derive organisation from the authenticated session. Set local context inside each transaction. Check permissions and ownership in services and enforce RLS for the non-owner role. Never run requests as migrator.
* Lock orders before allocations and batches in product, expiry, id order. Commit ledger, balance, order and idempotency result together. Add real PostgreSQL regression coverage for races and rollbacks.
* Modules are top-level packages under com.batchwise. Keep dependencies acyclic and enforce them with ArchUnit. Keep deployment assets in infra, documentation in docs and client work in frontend.

From repository root with Java 21, Maven 3.9+ and a running Docker engine:

    mvn -f backend/pom.xml clean verify
    docker compose up --build
    docker compose down

See docs/DEPLOY.md for environment setup. Never reuse local seed credentials outside development.
