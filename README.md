# Gamma

Gamma is the student directory and identity service for the [IT student division at Chalmers](https://chalmers.it).

## Modular monolith

One Spring Boot process serves the UI, API and background jobs. The five business modules share PostgreSQL and Redis. Each module owns its writes and publishes focused read models for other modules.

| Module | Responsibility |
| --- | --- |
| `identity` | Accounts, sign-in, credentials and recovery |
| `directory` | Groups, posts, memberships and yearbooks |
| `oauth-clients` | Clients, API keys and OAuth grants |
| `consent` | Approvals, withdrawals and contact reminders |
| `data-deletion` | Deletion requests and recipient notifications |

`app` wires the modules to Spring and the external protocols. `core` holds shared domain types, `application` holds shared policies and contracts, and `jdbc` provides database utilities. The build checks module dependencies and the [database ownership test](app/src/test/java/it/chalmers/gamma/adapter/secondary/jdbc/DatabaseOwnershipTest.java) checks table access, cross-module foreign keys and trigger writes against the migrated schema. The [module boundary test](app/src/test/java/it/chalmers/gamma/ModuleBoundaryTest.java) keeps each module's adapters to itself and lets only `app` use another module's repository. Revoking sessions advances the account generation and withdraws outstanding reset links in `identity`, which asks `oauth-clients` to delete the account's OAuth grants in the same PostgreSQL transaction. Redis session cleanup can retry independently. INFO keys can only read memberships for their configured group types. Every web query (`Get…` and `List…`) and every read-only service transaction answers from one PostgreSQL snapshot, so the rows it returns and the visibility rules applied to them are read at the same moment. Who is calling, and whether they are an administrator, is settled once when the request arrives, before that snapshot is taken. The [application boundary test](application/src/test/java/it/chalmers/gamma/app/ApplicationBoundaryTest.java) rejects a read-only transaction without it.

## Run locally

Use JDK 25, Docker, Node.js 22.22 or later and pnpm.

```sh
DEV_SERVICES_ENABLED=true PRODUCTION=false ./gradlew bootRun
```

Open [localhost:8081](http://localhost:8081). The [sample directory](app/src/main/resources/mock/mock.json) includes `dschrute` with password `password1337`. The initial administrator credentials appear in the local startup log. Keep mock data and bootstrap credentials out of production.

For hot reload, add `BASE_URL=http://localhost:5173` to the command and run `cd web && pnpm install --frozen-lockfile && pnpm dev` in another terminal. Open [localhost:5173](http://localhost:5173). Sign-in and passkeys depend on the browser origin.

## Verify

```sh
./gradlew check
(cd web && pnpm install --frozen-lockfile && pnpm lint && pnpm typecheck && pnpm format:check)
(cd e2e && pnpm install --frozen-lockfile && pnpm exec playwright install chromium)
make e2e
```

CI runs the cross-version suite against the published Linux AMD64 image of Gamma at `ff64790a` (schema v18). The Makefile pins its digest. To run it locally, use `make build-image` followed by `make test-upgrade`. Set `GAMMA_TEST_POSTGRES_IMAGE` and `GAMMA_TEST_REDIS_IMAGE` to rehearse with the same container versions as your deployment.

Each case uses disposable PostgreSQL and Redis containers and keeps the same browser origin and signing key across restarts. The failure test introduces an email collision in v18, checks the full database dump after rollback, starts the old application again and retries the upgrade with the conflict resolved.

On other architectures, use a native v18 image to avoid emulating the published build.

```sh
old=$(mktemp -d)
git archive ff64790acde0e15d36c01a8ff72d6b559632b5e0 | tar -x -C "$old"
(cd "$old" && ./gradlew :app:bootBuildImage --imageName=gamma-app:v18)
make build-image
GAMMA_UPGRADE_IMAGE=gamma-app:v18 make test-upgrade
```

The integration tests count SQL statements with `pg_stat_statements` in disposable PostgreSQL containers. Directory tests use 10,000 generated students, 2,000 group terms and 24,000 memberships across 20 years. The OAuth benchmark uses 10,000 encrypted OIDC grants for 9,800 accounts across nine clients. It measures individual lookups, revocations and batches of three reads concurrent with a revocation.

Run `./gradlew :directory:benchmarkDirectory :oauth-clients:benchmarkAuthorizations` for medians and 95th percentiles after five warmups and 40 measured calls per operation. Compare runs on the same host. Only query counts gate the build.

## Operate

Set `BASE_URL` to the public HTTPS origin. Supply PostgreSQL, Redis and mail credentials through the [environment settings](app/src/main/resources/application.yml). Persist the upload directory, keeping the trailing slash on `UPLOAD_FOLDER`. Back up the entire database, including `g_application_secret`, together with uploads and signing keys. The master secret protects authenticator credentials, queued mail and short-lived OAuth grants.

### Upgrade from v18

Run the three read-only checks against the existing database before the maintenance window.

- [check-email-identities.sql](operations/check-email-identities.sql) lists accounts whose email addresses differ only in case. Confirm the correct addresses with the owners and correct them through Gamma before upgrading. Login, recovery and uniqueness use the same case-insensitive identity and retain the original spelling.
- [check-info-key-scopes.sql](operations/check-info-key-scopes.sql) lists INFO keys and group types that a person's groups previously included outside the key's configured access. Review affected integrations before deployment. `/api/info/v1/blob`, `/api/info/v1/users/{id}` and `/api/client/v1/groups/for/{id}` now show an INFO key only the configured types. Grant a missing type only if the integration is entitled to every view.
- [check-client-keys.sql](operations/check-client-keys.sql) lists CLIENT keys whose client no longer exists. In v18 such a key could still read `/api/client/v1/superGroups` and failed with a server error wherever people are listed. The upgrade deletes these keys, so they answer 401 afterwards. Give an integration that still needs access a client and a new key before upgrading.

1. Rehearse on an isolated restore of the database with external mail disabled or directed to a test service. Check the restore before scheduling downtime.
2. Stop Gamma and run the checks again. Take a consistent backup of PostgreSQL, Redis, uploads and signing keys. Keep the existing public origin, database secrets and signing keys.
3. Start the new version. Flyway applies the pending migrations in a single PostgreSQL transaction. If a migration fails, verify that the schema history still ends at v18, resolve the cause and retry. A failure after the transaction commits needs separate recovery. Never run the v18 binary against the upgraded schema.
4. Gamma imports live OAuth grants from the Redis authorization index into PostgreSQL on startup and retires the old keys. If import is interrupted, restart the new version to resume. The import window closes one hour after migration. Later restarts skip completed imports. Redis continues to hold sessions, sign-in challenges and rate limits.
5. Check login, an existing session, a client authorization and the affected INFO integrations before reopening traffic.

The mail service must honor `Idempotency-Key` to prevent duplicate delivery when a response is lost. For the [service API](app/src/main/java/it/chalmers/gamma/adapter/primary/api), use a scoped key with `Authorization: pre-shared <id>:<token>`.

### Yearbooks

Administrators can review suggestions under **Groups → Alumni links**. A match appears only when every past term is dated and points to the same current group by name or historical name. Choose **Connect** to share a yearbook or **Keep separate** to set a suggestion aside. To change a link manually, open the alumni group and choose **Edit → Alumni of**. Memberships and access stay with the original group.

### Signing keys

Use a persistent [RSA private key](app/src/main/java/it/chalmers/gamma/security/SigningKeys.java) for `OAUTH2_SIGNING_KEY`. Without one, Gamma generates a temporary key at startup. To rotate it without interrupting clients, publish the next public key through `OAUTH2_VERIFICATION_KEYS` first. Wait for clients to refresh `/oauth2/jwks`. Switch signing keys and keep the previous public key in the verification list until its tokens expire. Never put the current signing key in both settings.

### Recovery

Set `ADMIN_SETUP=false` after initial provisioning and keep it disabled during recovery. Keep administrator passkeys on independent devices. Verify the user's identity and control of the stored recovery address before helping them recover access.

If the last administrator loses every passkey, a database operator can run these scripts with `psql -X -v user_id=UUID -f FILE` against the intended database. Verify the account UUID before each step.

1. Run [recover-admin.sql](operations/recover-admin.sql) to revoke old sign-in methods and sessions, withdraw admin access and enable email recovery.
2. Have the administrator use **Forgot password** to enroll a replacement passkey. Confirm their identity again, then run [restore-admin.sql](operations/restore-admin.sql) for the same UUID.

Offline token verification and external client sessions can outlive a Gamma session.

[License](LICENSE)
