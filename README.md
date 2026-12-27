# Gamma

Gamma is the student directory and sign-in service for the [IT student division at Chalmers](https://chalmers.it).

The [Spring Boot application](app) serves the [React interface](web), public API and OAuth endpoints. Gamma stores records in PostgreSQL and sessions in Redis.

## Run locally

Install JDK 25, Docker, Node.js 22.22 or later, and pnpm. Start Docker, then run

```sh
DEV_SERVICES_ENABLED=true PRODUCTION=false ./gradlew bootRun
```

Open [localhost:8081](http://localhost:8081). Sign in as `dschrute` with `password1337` or use the administrator credentials in the startup log. These accounts are for local development only.

## Run tests

```sh
./gradlew check
```

Java and browser tests use `postgres:16` and `redis:5.0` by default. Set `GAMMA_TEST_POSTGRES_IMAGE` and `GAMMA_TEST_REDIS_IMAGE` to try other versions.

For browser tests, install Chromium and the test dependencies first.

```sh
(cd e2e && pnpm install --frozen-lockfile && pnpm exec playwright install chromium)
make e2e
```

## Upgrading from v18

Run the three [pre-upgrade checks](operations) and back up PostgreSQL, Redis, uploads and signing keys before upgrading. Never run v18 against the upgraded database.

[License](LICENSE)
