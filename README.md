# Batchwise

A Java 21 procurement API for simulated pharmacies and distributors. A reservation changes balances, appends ledger entries and records the replayable response in one PostgreSQL transaction.

* [Domain model and decisions](docs/PLAN.md)
* [OpenAPI contract](docs/openapi.yaml)
* [Local setup and Render + Neon deployment](docs/DEPLOY.md)
* [Engineering conventions](AGENTS.md)

Run `mvn -f backend/pom.xml clean verify` with Maven 3.9+, a JDK 21 and Docker running. Testcontainers creates a separate PostgreSQL 18 database with generated credentials. No local .env is needed for tests. The integration suite uses real HTTP, bearer tokens and a non-owner database connection.

The scope is a synthetic-data portfolio backend. The frontend directory contains client integration notes. Organisation onboarding and catalog administration are operator tasks.
