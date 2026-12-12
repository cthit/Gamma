# Gamma

Gamma is the student directory and identity service for the [IT student division at Chalmers](https://chalmers.it).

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

## Operate

Set `BASE_URL` to the public HTTPS origin. Supply PostgreSQL, Redis and mail credentials through the [environment settings](app/src/main/resources/application.yml). Persist the upload directory, keeping the trailing slash on `UPLOAD_FOLDER`. Back up the entire database, including `g_application_secret`, together with uploads and signing keys. The master secret protects authenticator credentials and queued mail.

The mail service must honor `Idempotency-Key` to prevent duplicate delivery when a response is lost. For the [service API](app/src/main/java/it/chalmers/gamma/adapter/primary/api), use a scoped key with `Authorization: pre-shared <id>:<token>`.

### Yearbooks

Administrators can review suggestions under **Groups → Alumni links**. A match appears only when every past term is dated and points to the same current group by name or historical name. Choose **Connect** to share a yearbook or **Keep separate** to set a suggestion aside. To change a link manually, open the alumni group and choose **Edit → Alumni of**. Memberships and access stay with the original group.

### Signing keys

Use the same persistent [RSA private key](app/src/main/java/it/chalmers/gamma/security/SigningKeys.java) for `OAUTH2_SIGNING_KEY` on all instances. Without one, Gamma generates a temporary key at startup. To rotate it without interrupting clients, publish the next public key through `OAUTH2_VERIFICATION_KEYS` on every instance first. Wait for clients to refresh `/oauth2/jwks`. Switch signing keys and keep the previous public key in the verification list until its tokens expire. Never put the current signing key in both settings.

### Recovery

Set `ADMIN_SETUP=false` on every instance after initial provisioning and keep it disabled during recovery. Keep administrator passkeys on independent devices. Verify the user's identity and control of the stored recovery address before helping them recover access.

If the last administrator loses every passkey, a database operator can run these scripts with `psql -X -v user_id=UUID -f FILE` against the intended database. Verify the account UUID before each step.

1. Run [recover-admin.sql](operations/recover-admin.sql) to revoke old sign-in methods and sessions, withdraw admin access and enable email recovery.
2. Have the administrator use **Forgot password** to enroll a replacement passkey. Confirm their identity again, then run [restore-admin.sql](operations/restore-admin.sql) for the same UUID.

Offline token verification and external client sessions can outlive a Gamma session.

[License](LICENSE)
