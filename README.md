# Gamma

> **The Pragmatic Programmer**

Keep a rule close to the data it protects. Prove it with a failing example. Leave the next change easier to make.

Gamma is a **membership and identity management system** built for [Chalmers IT student division](https://chalmers.it). It serves as the central directory for members, groups, OAuth2 clients, and API keys.

- **Language:** Java 25
- **Framework:** Spring Boot 4.2.0
- **Build:** Gradle 9.9.3 (wrapper)
- **Database:** PostgreSQL 16+ with Flyway migrations
- **Cache/Sessions:** Redis 7+
- **UI:** React 19 with the React Compiler, TanStack Router and Query, shadcn/Radix and Tailwind CSS in [`web/`](web/README.md), talking to Gamma over protobuf ([Connect](https://connectrpc.com)) with messages and services from [`proto/`](proto/)
- **Auth:** Spring Security, OAuth2 Authorization Server, API keys


## Quick Start

### Prerequisites

- JDK 25 (Temurin recommended)
- Docker (for Testcontainers dev services and E2E tests)
- Node.js 22.22+ and pnpm (for the web interface and the E2E tests)

### Run locally

In bash:

```bash
# Starts Spring Boot with auto-started PostgreSQL and Redis via Testcontainers
DEV_SERVICES_ENABLED=true PRODUCTION=false ./gradlew bootRun
```

In PowerShell:

```powershell
$env:DEV_SERVICES_ENABLED="true"; $env:PRODUCTION="false"; ./gradlew bootRun
```

The app starts on `http://localhost:8081`. On first run, an admin user is auto-created (credentials logged to stdout).

### Mock data

When `PRODUCTION=false` or `IS_MOCKING=true`, Gamma loads mock data from `MOCK_DATA_RESOURCE` (default [`mock.json`](app/src/main/resources/mock/mock.json)) on startup. Each kind of data is only created if none of it exists yet. All mock users sign in with the password `password1337`.

The mock data can also specify OAuth2 clients and their authorities. The default `mock.json` has none, so add a `clients` section to your mock file to have your clients created on startup:

```json
"clients": [ {
  "id": "8e54391c-ec36-4054-a1a9-0a6f5c2aa948",
  "clientId": "MYAPPCLIENT0000000000000000001",
  "clientSecret": "my-app-secret",
  "redirectUrl": "http://localhost:3000/api/auth/callback/gamma",
  "prettyName": "My app",
  "description": { "sv": "Min app", "en": "My app" },
  "emailScope": true,
  "ownerId": "bc605869-9a4d-46ec-8a29-d00819d4c195",
  "apiKey": { "id": "ea917118-ce7c-47f2-b024-37e131c33e86", "token": "my-app-api-key" },
  "authorities": [ {
    "name": "admin",
    "superGroupIds": [ "aed27030-ad90-4526-855c-1e909b1dcecb" ],
    "superGroupPosts": [ {
      "superGroupId": "aed27030-ad90-4526-855c-1e909b1dcecb",
      "postId": "7bb1db15-730d-4864-bfc3-99abe7c0ccf8"
    } ],
    "userIds": [ "88eec5c2-5ebb-4e13-9a76-fcc4dac9e74f" ]
  } ]
} ]
```

| Field | Description |
|---|---|
| `id` | Client UUID |
| `clientId` | OAuth2 client ID, exactly 30 upper case letters and digits |
| `clientSecret` | Raw client secret, encoded when the client is created |
| `redirectUrl` | Redirect URL of your application |
| `emailScope` | Whether the client gets the `email` scope in addition to `openid profile` |
| `ownerId` | Id of the user that owns the client. Leave it out for an official client |
| `apiKey` | Optional client API key. Use it with `Authorization: pre-shared <id>:<token>` |
| `authorities` | Authority names (2-30 lower case letters and digits) with the ids of the super groups and users that have them. `superGroupPosts` gives the authority only to the members of a super group's groups who hold a post, such as the chairman of digIT |

The client IDs, secrets and API keys are also logged on startup. Clients are only created if the database has no clients yet.

### Run with custom services

```bash
export DB_HOST=localhost DB_PORT=5432 DB_NAME=gamma \
       DB_USER=gamma DB_PASSWORD=secret \
       REDIS_HOST=localhost REDIS_PORT=6379 \
       PRODUCTION=false
./gradlew bootRun
```

### Build Docker image

```bash
make build-image      # tags as gamma-app:test
# or
./gradlew bootBuildImage && docker image tag app:latest gamma-app:test
```

### Run E2E tests

Install the test dependencies and Chromium before the first run (and reinstall Chromium after updating Playwright):

```bash
(cd e2e && pnpm install && pnpm exec playwright install --with-deps chromium)
```

Then, from the repository root:

```bash
make e2e              # builds image then runs tests
# or with a specific version from GHCR
make test-e2e GAMMA_VERSION=1.2.3
```

When developing E2E tests, after the setup above and with `gamma-app:test` already built or pulled:

```bash
cd e2e && pnpm test
```


## Configuration

All configuration is environment-variable-driven via `application.yml`.

| Variable | Default | Description |
|---|---|---|
| `SERVER_PORT` | `8081` | HTTP port |
| `BASE_URL` | `http://localhost:8081` | Public base URL (used for redirect URIs, passkeys, etc.) |
| `DB_HOST` | `db` | PostgreSQL host |
| `DB_PORT` | `5432` | PostgreSQL port |
| `DB_NAME` | `postgres` | Database name |
| `DB_USER` | `postgres` | Database user |
| `DB_PASSWORD` | `postgres` | Database password |
| `REDIS_HOST` | `redis` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `REDIS_PASSWORD` | *(empty)* | Redis password |
| `PRODUCTION` | `true` | Production mode (disables dev services, mock data, etc.) |
| `OAUTH2_SIGNING_KEY` | *(empty)* | RSA private key that signs OAuth2 tokens. Will be required in production from v3, see [OAuth2 signing keys](#oauth2-signing-keys) |
| `OAUTH2_VERIFICATION_KEYS` | *(empty)* | Comma separated keys that are still published so the tokens they signed can be verified, but that no longer sign tokens |
| `DEV_SERVICES_ENABLED` | `false` | Auto-start PostgreSQL + Redis via Testcontainers |
| `IS_MOCKING` | `false` | Load mock data on startup |
| `MOCK_DATA_RESOURCE` | `classpath:/mock/mock.json` | Path to mock data JSON |
| `ADMIN_SETUP` | `true` | Auto-create admin user on first run |
| `UPLOAD_FOLDER` | `./uploads/` | File upload directory. Keep the trailing slash: uploads and reads use this value as a prefix, while defaults and cleanup use it as a directory. |
| `GOTIFY_KEY` | `123abc` | Gotify pre-shared key |
| `GOTIFY_BASE_URL` | `http://gotify:80` | Gotify service URL |
| `SESSION_TIMEOUT` | `43200` | Session timeout in seconds |
| `ROOT_DEBUG_LEVEL` | `INFO` | Root log level |
| `SERVER_SSL_ENABLED` | *(varies)* | Enable HTTPS |


## Signing in

Users sign in with a **passkey**, or with their **password** and a code from an **authenticator app** (TOTP) if they have set one up, or otherwise a **code mailed to their email**. Admins must sign in with a passkey: an admin who signs in with their password can only add a passkey until they have one, and can't use Gamma or sign in to other clients before that. A user who is made admin gets the same on their next request.

Everything is built on Spring Security:

- Passkeys use Spring Security's WebAuthn support (`http.webAuthn()`), which stores them in the `user_entities` and `user_credentials` tables. Passkeys must verify the user, for example with a fingerprint or PIN. They belong to the domain of `BASE_URL` and only work on it, so `BASE_URL` must be the address users open. Changing its domain makes every passkey stop working.
- Each way of signing in is a Spring Security factor (`FACTOR_PASSWORD`, `FACTOR_WEBAUTHN` and Gamma's `FACTOR_TOTP` and `FACTOR_EMAIL`), and the factors each user needs are required factors (`AllRequiredFactorsAuthorizationManager`). Changing how you sign in needs a sign in from the last 10 minutes.
- Authenticator app codes are checked with [java-otp](https://github.com/jchambers/java-otp) (HMAC-SHA1, six digits, 30 second steps), and each code can only be used once.
- Email codes (`/login/email`) are six random digits, valid for 10 minutes, kept in the session that gave the password and usable once. The page shows the address the code went to as its first and last character before the `@`, a fixed `***` and the domain. Each account gets at most 10 codes mailed and 10 wrong codes per day; a password change or recovery resets both limits. Admins sign in with passkeys and accounts without a password are unaffected.
- Registration asks for the email first: the registration link opens a page that only asks for it, a code like the sign-in one is mailed to it (`/register/confirm-email`), and the rest of the account (nick, names, sign-in method and password) is only asked for once the code is entered. The account is created in the same request that gives those details, so they are never kept. While waiting, Redis keeps only the registration link's token, the email and the code, as a hash of plain strings that it deletes when the registration link expires (at most 15 minutes after the email was given); the session only holds a random id for it. It is deleted as soon as the account is created, the registration link expires or is used, too many wrong codes are entered, or the user cancels. Too many wrong codes and cancelling also end the registration link, so that a shared computer's history can't be used to finish it. The code page shows the whole address so a typo can be spotted, and links back to change it. Each registration link gets at most 5 codes mailed and 10 wrong codes.
- After a code is entered (at sign-in or registration), or a password is reset through the emailed link, the browser can be remembered for 30 days (a checkbox, off by default) in the `gamma-trusted-browser` cookie (`Path=/login`, `HttpOnly`, `Secure`). It holds, per account, the time of the last confirmation and an HMAC-SHA256 of it and the user id, with a key derived from the master secret, so it holds no user id and does nothing without the password. A confirmation from before the account's sessions were last revoked (for example by a password change or reset) no longer counts. Signing out deletes only the session cookie, so the browser stays remembered.

Authenticator app secrets are encrypted with AES-256-GCM, with a fresh nonce, and each encrypted secret is bound to its user. The key is derived with HKDF-SHA256 from a random master secret that Gamma generates on first start and stores in `g_application_secret`, so there is nothing to configure. Because the master secret is in the same database, this protects against leaks of single tables or values, not against a leaked copy of the whole database or its backups. Back up and restore `g_application_secret` together with the rest of the database. If its row is lost, Gamma generates a new master secret and logs that it did, and then refuses to start while there are authenticator app secrets it can't decrypt. Either replace the `master` row with the one from the backup (Gamma has already stored a new value, so update the row rather than insert it), or delete the affected `g_user_totp` rows. Deleting them turns the authenticator app off for those users without telling them, so their accounts can be signed in to with the password and an email code until they set up an app again: let them know. Gamma reads the master secret only when it starts, so then restart Gamma.

Removing a passkey or password, changing a password, and replacing or removing an authenticator app revoke previous Gamma sessions. Adding an authenticator app for the first time makes existing password sessions require its code. Credential changes and recovery send a notification to the account's email after the change commits. Changing admin membership also requires a sign-in from the last 10 minutes.

Keep at least two passkeys on independently accessible devices or security keys, especially for admins. An admin loses password access as soon as their first passkey is added.

Choosing passkeys replaces the password: adding a passkey removes the user's password and authenticator app, wherever it is added. Users then sign in with passkeys only.

To go back to a password, a user who isn't an admin removes their last passkey, which asks for a new password and saves it in the same change. They then sign in with the password and an email code, or a code from an authenticator app they set up later. The browser they chose the password in isn't asked for an email code for 30 days, so an outdated email doesn't lock them out. An admin can remove their last passkey without choosing a password, as long as another admin can still sign in, and then needs another admin to recover them.

Users manage this under **Sign in and security** (`/me/security`): add and remove passkeys, set up an authenticator app (QR code, or the key typed in by hand) while they use a password, and turn email recovery off.

### Getting back in

- **Email recovery**: the forgot password link lets the user set a new password, or start setting up a passkey instead. Both paths remove old passkeys and revoke previous Gamma sessions and OAuth authorization. Starting passkey setup also removes the old password immediately. For users with an authenticator app the link only resets the password, so the app is still needed. Admins can never recover by email.
- **Recovery key**: users with an authenticator app, and users who turn off email recovery, get a 64 character recovery key. It is shown once, and has to be typed back on the next page before it is saved, as a hash. Signing in with it (`/login/recovery`) removes their passkeys, password and authenticator app, signs them out everywhere, and lets them set up a new passkey or password. The key stops working once they have, so a setup that is left half way can be started again with the same key.
- **Admin recovery**: after verifying the person's identity, an admin can reset their account from the user's page with recent passkey confirmation. This revokes old passwords, passkeys, authenticator apps, recovery keys and Gamma sessions, and displays a single-use recovery link valid for 15 minutes. Give the link directly to the verified person through a trusted channel; access to the old email address is not needed. If they choose a password, the browser they set it up in is remembered for email codes, so they can sign in there and verify a new address; the same goes for a password set up with a recovery key. The link opens restricted credential setup, including saving a recovery key. Email recovery stays off until the user verifies a current address through Change email in their profile, then explicitly turns it on. Existing pending email changes are invalidated. To recover another admin, first remove their admin rights, recover them, and restore their rights after they enroll a new passkey. Admins are trusted to recover other accounts; the acting admin cannot recover their own account this way. An admin changing a user's email on the user's page also needs recent passkey confirmation, turns email recovery off until the user verifies the address through Change email, invalidates pending email changes, and notifies both the previous and the new address.

Gamma refuses to change admins, lock or delete accounts, or remove passkeys when that would leave no admin who is not locked and has a passkey.

If the last admin loses all their passkeys, a database operator must verify their identity and establish an email address they can currently access. Update the stored email first if it is outdated. Then remove their passkeys and admin rights and enable recovery for that address using the transaction below, let them enroll a new passkey through the forgot password page, and restore their rights:

```sql
BEGIN;
-- Gamma stores these timestamps as UTC
SET LOCAL TIME ZONE 'UTC';
SELECT user_id FROM g_user WHERE user_id = '<user id>' FOR UPDATE;
DELETE FROM user_entities WHERE name = '<user id>';
DELETE FROM g_admin_user WHERE user_id = '<user id>';
DELETE FROM g_user_totp WHERE user_id = '<user id>';
DELETE FROM g_user_recovery_key WHERE user_id = '<user id>';
DELETE FROM g_password_reset WHERE user_id = '<user id>';
DELETE FROM g_email_change WHERE user_id = '<user id>';
UPDATE g_user
SET password = NULL,
    email_recovery = true,
    email_recovery_requires_verification = false,
    sessions_revoked_at = greatest(coalesce(sessions_revoked_at, clock_timestamp()), clock_timestamp()),
    version = version + 1,
    updated_at = clock_timestamp()
WHERE user_id = '<user id>';
COMMIT;
-- after they have set up a new passkey:
INSERT INTO g_admin_user (user_id, created_at) VALUES ('<user id>', timezone('UTC', now()));
```

Revocation is checked when Gamma exchanges authorization codes, serves UserInfo, or looks up an OAuth authorization. Already issued JWTs verified offline by other services remain valid until their expiry, and those services manage their own sessions. Gamma cannot end those external sessions by deleting its browser session.

## OAuth2 signing keys

Gamma signs ID tokens and access tokens with the RSA key in `OAUTH2_SIGNING_KEY` and publishes its public key at `/oauth2/jwks`. Without one, a temporary key is generated on every start, so tokens stop working when Gamma restarts and instances can't verify each other's tokens. Running in production without `OAUTH2_SIGNING_KEY` is deprecated, and Gamma v3 will refuse to start without it ([#1004](https://github.com/cthit/Gamma/issues/1004)).

Both settings take PEM content directly or the location of a PEM file, such as `/run/secrets/gamma-signing-key.pem` or `file:/run/secrets/gamma-signing-key.pem`. Each key gets its [RFC 7638](https://www.rfc-editor.org/rfc/rfc7638) thumbprint as key id (`kid`), so every instance that uses the same key publishes the same key id. Keys must be RSA keys of at least 2048 bits.

Create a key with:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out gamma-signing-key.pem
```

### Rotating the signing key

1. Create a new key as above.
2. Add the new key to `OAUTH2_VERIFICATION_KEYS` and deploy that to every instance. Every instance now publishes and accepts the new key before any of them signs with it. Give clients that cache the published keys time to fetch them again.
3. Set `OAUTH2_SIGNING_KEY` to the new key, remove the new key from `OAUTH2_VERIFICATION_KEYS` and add the previous key there instead, then deploy. The previous key's public key is enough: `openssl pkey -in previous-key.pem -pubout`. Tokens signed by the previous key still verify.
4. Once the tokens signed by the previous key have expired, remove it from `OAUTH2_VERIFICATION_KEYS` and deploy. ID tokens live for 30 minutes and access tokens for 5 minutes, so waiting a day is plenty.

Gamma refuses to start if the same key is configured twice, for example as both the signing key and a verification key.


## API Keys

Gamma issues scoped API keys for service-to-service access. On first startup with mock data, example keys are created and logged.

| Key Type | Purpose |
|---|---|
| `INFO` | Read public info (`/api/info/v1`): groups, super groups, members |
| `ACCOUNT_SCAFFOLD` | Google account sync data (`/api/account-scaffold/v1`) |
| `ALLOW_LIST` | Registration allow-list management (`/api/allow-list/v1`) |
| `CLIENT` | OAuth2 client-level API access |

When developing a service that consumes Gamma APIs, obtain the appropriate key type and pass its ID and token via the `Authorization` header using the `pre-shared` scheme:

```http
GET /api/info/v1/groups
Authorization: pre-shared <api_key_id>:<api_key_token>
```


## Developing

### Code style

Google Java Format is enforced by Spotless. Run before committing:

```bash
./gradlew spotlessApply
```

### Database migrations

Flyway migrations live in `app/src/main/resources/db/migration/`. Migration files follow the `V<version>__<description>.sql` naming convention.

### Changing persistence

1. For a write, put the operation on the repository interface in the owning domain. Use typed identifiers and return domain values. Give a read its own query and return the smallest view the caller needs.
2. Implement it with Spring JDBC under the context’s `adapter/secondary/jdbc/` package. Bind values as parameters. Keep each write and its version or lock check in the same transaction. Translate known database constraints into the corresponding domain failures.
3. Exercise the repository against PostgreSQL with `./gradlew :jdbc:test`. The tests use Testcontainers and the same Flyway migrations as the running application.

An example is a group edit. `Group.revise` preserves the group's identity, creation time, images and roster. `GroupRepositoryAdapter` locks the row, checks the version again and applies the changes returned by `Group.rosterChangesSince`. A membership is identified by its user and post within the group. One member may hold several posts.

Only an administrator can replace the full roster through `GroupFacade`. A member may see a partial roster because locked accounts can be hidden. For a member's image or unofficial post name edit, use the dedicated repository operation. It changes just the requested fields and advances the same group version.

### Adding a new REST endpoint

1. Add the use case under `it.chalmers.gamma.app` in the context that owns the rule.
2. Create an adapter in the Boot module under `adapter/primary/api/` (`@RestController` with request/response DTOs).
3. Wire in the facade and use `AccessGuard` for authorization.
4. Add E2E tests in `e2e/tests/api/`.

### Adding UI pages

1. Add the messages and RPCs the page needs to a service in `proto/gamma/web/v1/`. Gradle generates a Java interface for each service, and `pnpm generate` (in `web/`) the TypeScript client.
2. Implement the service in `adapter/primary/rpc/<area>/` on top of the facades, and give its RPCs access rules in `security/RpcAccessRules.java`. RPCs are reachable only from Gamma's own pages, with the session cookie (`RpcOriginFilter`).
3. Add the page as a route in `web/src/routes/`. Its loader loads the data before the page is shown, so nothing shifts. See [`web/README.md`](web/README.md).
4. Add E2E tests in `e2e/tests/ui/`.


## Architecture

Gamma runs as one Spring Boot application. We use domain-driven design (DDD) to divide the work into five bounded contexts. Each context owns its use cases and persistence adapters. Start with the context that decides whether a change is allowed.

| Context | Rules and entry points | Storage |
| --- | --- | --- |
| [Identity](identity/src/main/java/it/chalmers/gamma) | Accounts, password changes, passkeys, recovery, administrator access and profile editing. Start with `SignInState`, `SignInMethodsFacade` or `MeFacade`. | Account and credential repositories, pending registrations |
| [Directory](directory/src/main/java/it/chalmers/gamma) | Membership and group edits in `GroupFacade`. Read views in `Yearbook` and `DirectorySearch`. | Groups, posts, image references and `JdbcDirectoryQueries` |
| [OAuth Clients](oauth-clients/src/main/java/it/chalmers/gamma) | Client ownership, scopes, registration and API keys. | Client and API key repositories, Redis authorizations |
| [Consent](consent/src/main/java/it/chalmers/gamma) | `ClientApprovals` coordinates grants, withdrawals, contact reminders and the effect on deletion requests. | Approval and reminder writes, approved people queries |
| [Data Deletion](data-deletion/src/main/java/it/chalmers/gamma) | `DeletionOverview`, `DataDeletionRecorder` and `DataDeletionDigestService` track requests, reapproval, clearance and reminders. | Deletion requests and retention |

Identity uses Directory and Data Deletion. OAuth Clients uses Directory. Consent uses Data Deletion. Keep the reverse dependencies out of the build. When a use case needs another context’s data, prefer a narrow interface or a dedicated read projection.

Four projects support the contexts.

- [core](core/src/main/java/it/chalmers/gamma/app) contains shared plain Java aggregates, typed identifiers, validation and contracts. Its production code needs only `java.base`. [Group](core/src/main/java/it/chalmers/gamma/app/group/domain/Group.java) defines roster changes independently of Spring.
- [application](application/src/main/java/it/chalmers/gamma/app) supplies shared caller checks, throttling and ports such as `CurrentActor` and `AuthorizationRevocations`.
- [jdbc](jdbc/src/main/java/it/chalmers/gamma/adapter/secondary/jdbc) supplies common row mapping, secret handling and the notification outbox. Its integration tests exercise the context repositories together on PostgreSQL.
- [app](app/src/main/java/it/chalmers/gamma) wires Spring Boot, security, REST, Connect, scheduling, external delivery and Flyway. Keep existing session class names stable when moving files between modules.

Run `./gradlew :core:test :application:test :identity:test` for fast feedback. The core tests check domain dependencies and the public profile shape. The application boundary test inspects compiled application classes from all five contexts for direct transport, persistence or security dependencies.

### Reads and writes

Gamma uses command query responsibility segregation (CQRS) where a screen or integration needs a different shape of data from a write. Both paths use the same PostgreSQL tables. A committed change is available to the next query without waiting for a background projection.

- On the write path, start with the action and its invariants. A group can reject a duplicate assignment and a stale version before the repository applies a roster change.
- On the read path, start with the fields the caller may see. A directory card uses public profile data. A membership list needs one row per assignment. A client restriction needs only the distinct supergroup IDs. None of those reads requires credentials or the other members of the group.
- Keep external delivery separate. The outbox retries notifications and cleanup after commit. It never grants access or decides the result of a command.

### Following a directory request

1. After origin and security checks, Spring MVC routes `PeopleService/GetPerson` through `RpcDispatcher`. `RpcCodec` supports protobuf and JSON. `RpcExceptionAdvice` maps failures for this controller.
2. `PeopleRpc` asks `Yearbook` for a profile and history. `AccessGuard.requireUser()` requires a fully signed-in caller and supplies the caller’s visibility level.
3. `JdbcDirectoryQueries` uses `EXISTS` to select the person’s groups before reading visible teammates. Current rosters use `DISTINCT ON` to select the newest term per supergroup. Post holders and search have dedicated queries. These reads skip credential loading and aggregate reconstruction.
4. `PublicProfileRows` selects only the seven fields needed by `PublicProfile`, which has no email property. `PersonalProfile` and `AdminProfile` are independent types behind separate access checks. The UI also masks addresses on authorized screens.

For writes, load and lock the affected aggregate. [GroupRepositoryAdapter](directory/src/main/java/it/chalmers/gamma/adapter/secondary/jdbc/group/GroupRepositoryAdapter.java) checks the expected version before applying roster changes. A partial roster is never a replacement roster.

### Sign-in transitions

[SignInState](identity/src/main/java/it/chalmers/gamma/app/signin/domain/SignInState.java) represents sign-in methods, setup progress, recovery permissions and required factors. Read stored facts again under the sign-in lock before a credential change. Map a refused transition to the existing use-case error.

- A member can exchange a last passkey for a password. Removing it outright requires another way to sign in. The separate administrator guard protects the last usable administrator.
- Only an unlocked member can enter administrator recovery. The recovery link starts restricted setup with email recovery disabled. A required replacement key must be saved before choosing a sign-in method. Completed setup cannot be used a second time.
- Email recovery with an authenticator requires password setup. Administrators normally need a passkey. First enrollment has its own factor policy.

### Delivery and cleanup

Flyway V19 adds `g_notification_outbox` and extends the existing `g_image_removal` queue to group avatars and banners. No additional service or environment variable is required.

A database change and its queued notification commit together. Messages submitted outside a database transaction are persisted before the first send. Redis operations remain separate from PostgreSQL. Payloads use AES-GCM with a purpose-specific key derived from the existing master secret and are bound to the delivery ID. Restore the master secret with the database.

Workers lease due messages with `FOR UPDATE SKIP LOCKED`. A lease lasts two minutes. Failed attempts back off from five seconds to fifteen minutes. Codes and links expire after ten minutes in the queue, alerts and daily digests after one day. Acknowledgment clears the payload. The delivery ID stays until expiry to suppress duplicate submissions, including a second digest for the same recipient and local day.

Every HTTP attempt carries the same `Idempotency-Key` for that delivery. If a mail provider accepts a request and its response is lost, the provider must honor this key to suppress a duplicate. The worker retries until acknowledgment or expiry.

Image removal is keyed by URI. The worker rechecks live references before unlinking, treats an absent file as success and retries failed deletes after five minutes. A rolled-back replacement leaves the original image in place.

## Testing

### Java tests

`./gradlew test` runs the Java tests, and `./gradlew check` also checks the formatting with Spotless. The JDBC tests start PostgreSQL. Tests that run all of Gamma, such as `EveryPageCarriesItsPolicyTest`, also start Redis. Both use Testcontainers and need Docker.

### E2E tests (Playwright + TypeScript)

The E2E suite lives in `e2e/` and uses Playwright with Testcontainers to orchestrate PostgreSQL, Redis, Gotify, and Gamma Docker containers.

Complete the [E2E setup](#run-e2e-tests), including installing Chromium and building or pulling `gamma-app:test`, before running these commands from the repository root.

```bash
# Run all E2E tests
cd e2e && pnpm test

# Run with UI mode
cd e2e && pnpm test:ui

# Checks
cd e2e && pnpm run format:check && pnpm run typecheck && pnpm run lint
```

Test files follow the `**/*.it.ts` naming convention:
- `tests/api/`: API-level integration tests
- `tests/ui/`: Browser-level UI tests


## Project links

- GitHub: https://github.com/cthit/gamma
- Docker images: `ghcr.io/cthit/gamma`

## License

Zero-Clause BSD (0BSD). See [LICENSE](LICENSE).
