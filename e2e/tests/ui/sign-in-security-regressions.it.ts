import { revealSecret } from "../../helpers/private-fields";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { enterEmailCodeIfAsked, login, logout } from "../../helpers/auth";
import {
  addPasskey,
  signInWithPasskey,
  useVirtualAuthenticator,
  useAnotherVirtualAuthenticator,
} from "../../helpers/passkeys";
import { currentTimeStep, totpCode } from "../../helpers/totp";
import { saveRecoveryKey } from "../../helpers/recovery-key";
import {
  signInCodeCount,
  waitForMailLink,
  waitForMail,
} from "../../helpers/mail";
import {
  createUserClientViaUi,
  authorizeClientWithPkce,
  exchangeCode,
} from "../../helpers/oauth";
import { sql as query } from "../../helpers/sql";
import path from "node:path";
import type { Page } from "@playwright/test";
import { csrfTokenOf } from "../../helpers/a11y";
import { csrfToken, rpc, rpcJson, rpcRedirect } from "../../helpers/rpc";
import { startMockGamma, adminCredentials } from "../../helpers/gamma";
import { stopGammaInstance, type GammaEnvironment } from "../../gamma-setup";
import { defined } from "../../helpers/defined";

test("OAuth token revocation accepts an untyped token and removes UserInfo access", async ({
  page,
  request,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    "Token revocation",
  );
  const grant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
  );
  const issued = await exchangeCode(request, gamma.url, client, grant);
  expect(issued.status()).toBe(200);
  const { access_token: token } = (await issued.json()) as {
    access_token: string;
  };
  const headers = {
    Authorization: `Basic ${Buffer.from(`${client.clientId}:${client.clientSecret}`).toString("base64")}`,
  };
  const unknown = await request.post(`${gamma.url}/oauth2/revoke`, {
    headers,
    form: { token: "unknown-token" },
  });
  expect(unknown.status()).toBe(200);
  const revoked = await request.post(`${gamma.url}/oauth2/revoke`, {
    headers,
    form: { token },
  });
  expect(revoked.status()).toBe(200);
  const userinfo = await request.get(`${gamma.url}/oauth2/userinfo`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  expect(userinfo.status()).toBe(401);
});

async function startPasskeyRecovery(
  page: Page,
  baseUrl: string,
  env: GammaEnvironment,
  cid: string,
  email: string,
) {
  await page.goto(`${baseUrl}/forgot-password`);
  await page.getByLabel("Cid or Email", { exact: true }).fill(cid);
  await page.getByRole("button", { name: /reset|send/i }).click();
  await page.goto(
    await waitForMailLink(
      env.gotify,
      baseUrl,
      email,
      "/forgot-password/finalize",
    ),
  );
  await page
    .getByRole("button", { name: "Set up a passkey", exact: true })
    .click();
  await expect(page).toHaveURL(/\/sign-in-setup/);
}

test("email passkey recovery revokes old credentials before registering a replacement", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await addPasskey(page, "Old device");
  await expect(page.getByRole("row", { name: /Old device/ })).toBeVisible();
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const recovery = await context.newPage();
    await startPasskeyRecovery(
      recovery,
      gamma.url,
      env,
      "jhalpert",
      "jhalpert@example.org",
    );
    await page.goto(`${gamma.url}/me/security`);
    await expect(page).toHaveURL(/\/login/);
    await page.getByRole("button", { name: "Sign in with a passkey" }).click();
    await expect(
      page.getByText("That didn't work. Try again.", { exact: true }),
    ).toBeVisible();
    await addPasskey(recovery, "Replacement device");
    await expect(
      recovery.getByRole("heading", { name: "You're all set" }),
    ).toBeVisible();
    await recovery
      .getByRole("button", { name: "Continue to signing in" })
      .click();
    await signInWithPasskey(recovery);
    await expect(recovery.getByText("Hey, Big Tuna!")).toBeVisible();
    await recovery.goto(`${gamma.url}/me/security`);
    await expect(recovery.getByRole("row", { name: /Old device/ })).toHaveCount(
      0,
    );
    await expect(
      recovery.getByRole("row", { name: /Replacement device/ }),
    ).toBeVisible();
  } finally {
    await context.close();
  }
});

test("replacing an authenticator app revokes old completed MFA sessions", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const { secret, step } = await enableTotp(page, gamma.url);
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const other = await context.newPage();
    await rawPassword(other, gamma.url);
    await other
      .getByLabel("Six digit code", { exact: true })
      .fill(totpCode(secret, Math.max(step, currentTimeStep()) + 1));
    await other.getByRole("button", { name: "Continue", exact: true }).click();
    await expect(other.getByText("Hey, Big Tuna!")).toBeVisible();
    await expect(
      page.getByRole("button", { name: "Remove authenticator app" }),
    ).toBeVisible();
    const start = await rpcJson<{ location: string }>(
      page,
      gamma.url,
      "SignInMethodsService/StartTotpSetup",
    );
    expect(start.location).toBe("/me/security/totp");
    await page.goto(`${gamma.url}/me/security/totp`);
    const replacement = (
      await revealSecret(page, "authenticator app key")
    ).replace(/\s/g, "");
    await page
      .getByLabel("Code from the app", { exact: true })
      .fill(totpCode(replacement, currentTimeStep()));
    await page.getByRole("button", { name: "Turn on", exact: true }).click();
    await expect(page).toHaveURL(/\/login\?security-changed/);
    await other.goto(`${gamma.url}/me/security`);
    await expect(other).toHaveURL(/\/login/);
  } finally {
    await context.close();
  }
});

const masterSecretQuery =
  "SELECT encode(value, 'hex') FROM g_application_secret";

function sqlIn(env: GammaEnvironment) {
  return (statement: string) => query(env.postgres, statement);
}

test("a restart reuses the master secret and accepts existing TOTP secrets", async ({
  page,
  gamma,
  env,
}) => {
  const sql = sqlIn(env);

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const { secret, step } = await enableTotp(page, gamma.url);
  const encrypted = await sql(
    "SELECT secret FROM g_user_totp WHERE user_id=(SELECT user_id FROM g_user WHERE cid='jhalpert')",
  );
  expect(encrypted).toMatch(/^v1:/);
  const before = await sql(masterSecretQuery);
  expect(before).toMatch(/^[0-9a-f]{64}$/);

  const second = await startMockGamma(env, {
    waitForAdminCredentials: false,
    waitForBootstrapApiKeys: false,
  });
  try {
    expect(await sql(masterSecretQuery)).toBe(before);
    await page.context().clearCookies();
    await rawPassword(page, second.url);
    await page
      .getByLabel("Six digit code", { exact: true })
      .fill(totpCode(secret, Math.max(step, currentTimeStep()) + 1));
    await page.getByRole("button", { name: "Continue", exact: true }).click();
    await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  } finally {
    await stopGammaInstance(second);
  }
});

test("startup is refused when the master secret no longer decrypts TOTP secrets", async ({
  page,
  gamma,
  env,
}) => {
  const sql = sqlIn(env);
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await enableTotp(page, gamma.url);
  const before = await sql(masterSecretQuery);

  await sql("DELETE FROM g_application_secret");
  await expect(
    startMockGamma(env, {
      waitForAdminCredentials: false,
      waitForBootstrapApiKeys: false,
    }),
  ).rejects.toThrow();

  const generated = await sql(masterSecretQuery);
  expect(generated).toMatch(/^[0-9a-f]{64}$/);
  expect(generated).not.toBe(before);
});

async function rawPassword(page: Page, baseUrl: string) {
  await page.goto(`${baseUrl}/login`);
  await page.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
  await page.getByLabel("Password", { exact: true }).fill("password1337");
  await page.getByRole("button", { name: "Login", exact: true }).click();
}

async function enableTotp(page: Page, baseUrl: string) {
  await page.goto(`${baseUrl}/me/security`);
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();
  const secret = (await revealSecret(page, "authenticator app key")).replace(
    /\s/g,
    "",
  );
  const step = currentTimeStep();
  await page
    .getByLabel("Code from the app", { exact: true })
    .fill(totpCode(secret, step));
  await page.getByRole("button", { name: "Turn on", exact: true }).click();
  const key = await saveRecoveryKey(page);
  await expect(
    page.getByText("Your authenticator app is set up."),
  ).toBeVisible();
  return { secret, step, key };
}

test("removing a passkey revokes sessions and prevents the removed device enrolling a replacement", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await addPasskey(page, "Lost laptop");
  await expect(
    page.getByText("The passkey was added. You sign in with passkeys only."),
  ).toBeVisible();
  const id = await useVirtualAuthenticator(page);
  const cdp = await page.context().newCDPSession(page);
  const { credentials } = await cdp.send("WebAuthn.getCredentials", {
    authenticatorId: id,
  });
  await useAnotherVirtualAuthenticator(page);
  await addPasskey(page, "Safe phone");
  await expect(page.getByRole("row", { name: /Safe phone/ })).toBeVisible();

  const ctx = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const attacker = await ctx.newPage();
    const aid = await useVirtualAuthenticator(attacker);
    const acdp = await ctx.newCDPSession(attacker);
    for (const credential of credentials)
      await acdp.send("WebAuthn.addCredential", {
        authenticatorId: aid,
        credential,
      });
    await attacker.goto(`${gamma.url}/login`);
    await signInWithPasskey(attacker);
    await expect(attacker.getByText("Hey, Big Tuna!")).toBeVisible();
    await page
      .getByRole("row", { name: /Lost laptop/ })
      .getByRole("button", { name: "Remove" })
      .click();
    await page
      .getByRole("alertdialog")
      .getByRole("button", { name: "Remove" })
      .click();
    await expect(page).toHaveURL(/\/login\?security-changed/);
    await attacker.goto(`${gamma.url}/me/security`);
    await expect(attacker).toHaveURL(/\/login/);
    await signInWithPasskey(page);
    await page.goto(`${gamma.url}/me/security`);
    await expect(page.getByRole("row", { name: /Lost laptop/ })).toHaveCount(0);
    await expect(page.getByRole("row", { name: /Safe phone/ })).toBeVisible();
    await expect
      .poll(() =>
        waitForMail(env.gotify, "jhalpert@example.org", /sign-in security/),
      )
      .toContain("A passkey was removed");
  } finally {
    await ctx.close();
  }
});

test("email recovery removes old passkeys and revokes their sessions", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await addPasskey(page, "Compromised laptop");
  await expect(
    page.getByRole("row", { name: /Compromised laptop/ }),
  ).toBeVisible();
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const recovery = await ctx.newPage();
    await recovery.goto(`${gamma.url}/forgot-password`);
    await recovery.getByLabel("Cid or Email", { exact: true }).fill("jhalpert");
    await recovery.getByRole("button", { name: /reset|send/i }).click();
    const link = await waitForMailLink(
      env.gotify,
      gamma.url,
      "jhalpert@example.org",
      "/forgot-password/finalize",
    );
    await recovery.goto(link);
    await recovery
      .getByLabel("Password", { exact: true })
      .fill("Recovered-password-1337");
    await recovery
      .getByLabel("Confirm password", { exact: true })
      .fill("Recovered-password-1337");
    await recovery.getByRole("button", { name: /reset|save|change/i }).click();
    await expect(recovery).toHaveURL(/\/login\?password-reset/);
    await page.goto(`${gamma.url}/me/security`);
    await expect(page).toHaveURL(/\/login/);
    await page.getByRole("button", { name: "Sign in with a passkey" }).click();
    await expect(
      page.getByText("That didn't work. Try again.", { exact: true }),
    ).toBeVisible();
    await login(
      recovery,
      gamma.url,
      "jhalpert",
      "Recovered-password-1337",
      "Big Tuna",
    );
    await recovery.goto(`${gamma.url}/me/security`);
    await expect(recovery.getByText("You have no passkeys yet.")).toBeVisible();
  } finally {
    await ctx.close();
  }
});

test("a partial password sign-in cannot authorize previously approved OAuth client", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    "MFA bypass probe",
  );
  await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
  );
  await page.goto(`${gamma.url}/`);
  await enableTotp(page, gamma.url);
  await logout(page);
  await rawPassword(page, gamma.url);
  await expect(page).toHaveURL(/\/login\/totp/);
  const url = new URL("/oauth2/authorize", gamma.url);
  url.search = new URLSearchParams({
    response_type: "code",
    client_id: client.clientId,
    redirect_uri: client.redirectUri,
    scope: "openid profile email",
    state: "probe",
  }).toString();
  await page.goto(url.toString());
  await expect(page).toHaveURL(/\/login\/totp/);
});

test("recovery revokes pending OAuth codes and existing access to UserInfo", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    "Revocation probe",
  );
  const grant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
  );
  const issuedGrant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
  );
  const issued = await exchangeCode(
    page.request,
    gamma.url,
    client,
    issuedGrant,
  );
  expect(issued.status()).toBe(200);
  const tokens = (await issued.json()) as { access_token: string };
  await page.goto(`${gamma.url}/me/security`);
  await page.getByRole("button", { name: "Turn off email recovery" }).click();
  const key = await saveRecoveryKey(page);
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const recovery = await ctx.newPage();
    await recovery.goto(`${gamma.url}/login/recovery`);
    await recovery.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
    await recovery.getByLabel("Recovery key", { exact: true }).fill(key);
    await recovery
      .getByRole("button", { name: "Continue", exact: true })
      .click();
    await expect(recovery).toHaveURL(/\/sign-in-setup/);
    await page.goto(`${gamma.url}/`);
    await expect(page).toHaveURL(/\/login/);
    const result = await exchangeCode(ctx.request, gamma.url, client, grant);
    expect(result.status()).toBe(400);
    expect(((await result.json()) as { error: string }).error).toBe(
      "invalid_grant",
    );
    const userinfo = await ctx.request.get(`${gamma.url}/oauth2/userinfo`, {
      headers: { Authorization: `Bearer ${tokens.access_token}` },
    });
    expect(userinfo.status()).toBe(401);
  } finally {
    await ctx.close();
  }
});

test("concurrent TOTP code redemption succeeds only once with encrypted secrets", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const { secret, step } = await enableTotp(page, gamma.url);
  const stored = await query(
    env.postgres,
    "SELECT secret FROM g_user_totp WHERE user_id=(SELECT user_id FROM g_user WHERE cid='jhalpert')",
  );
  expect(stored).toMatch(/^v1:/);
  expect(stored).not.toContain(secret);
  const contexts = await Promise.all([
    browser.newContext({ ignoreHTTPSErrors: true }),
    browser.newContext({ ignoreHTTPSErrors: true }),
  ]);
  try {
    const pages = await Promise.all(contexts.map((c) => c.newPage()));
    await Promise.all(pages.map((p) => rawPassword(p, gamma.url)));
    for (const p of pages) await expect(p).toHaveURL(/\/login\/totp/);
    const withCsrf = await Promise.all(
      pages.map(async (p) => ({
        page: p,
        csrf: await csrfTokenOf(
          p.getByLabel("Six digit code", { exact: true }),
        ),
      })),
    );
    const code = totpCode(secret, Math.max(step, currentTimeStep()) + 1);
    const responses = await Promise.all(
      withCsrf.map(({ page: p, csrf }) =>
        p.request.post(`${gamma.url}/login/totp`, {
          form: { code, _csrf: csrf },
          maxRedirects: 0,
        }),
      ),
    );
    const redirects = responses.map(
      (r) =>
        new URL(
          defined(r.headers()["location"], "a redirect after the code"),
          gamma.url,
        ),
    );
    expect(
      redirects.filter(
        (u) => u.pathname === "/login/totp" && u.searchParams.has("error"),
      ),
    ).toHaveLength(1);
    expect(redirects.filter((u) => u.pathname === "/")).toHaveLength(1);
  } finally {
    await Promise.all(contexts.map((c) => c.close()));
  }
});

test("last-admin recovery survives a restart and requires a new passkey without reviving old sessions", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const oldSession = await page.context().storageState();
  const sql = sqlIn(env);
  const userId = await sql(`SELECT user_id FROM g_user WHERE cid='${cid}'`);
  const operator = "operator";
  const email = "operator@example.org";
  const adminCount = () =>
    sql(`SELECT count(*) FROM g_admin_user WHERE user_id='${userId}'`);
  await sql(
    `UPDATE g_user SET cid='${operator}', email='${email}', email_recovery=FALSE,
       email_recovery_requires_verification=TRUE WHERE user_id='${userId}'`,
  );
  await env.postgres.copyFilesToContainer(
    ["recover-admin.sql", "restore-admin.sql"].map((file) => ({
      source: path.resolve(__dirname, "../../../operations", file),
      target: `/tmp/${file}`,
    })),
  );
  const run = (step: "recover" | "restore") =>
    env.postgres.exec([
      "psql",
      "-X",
      "-U",
      env.postgres.getUsername(),
      "-d",
      env.postgres.getDatabase(),
      "-v",
      `user_id=${userId}`,
      "-f",
      `/tmp/${step}-admin.sql`,
    ]);

  const removed = await run("recover");
  expect(removed.exitCode, removed.stderr).toBe(0);
  expect(await adminCount()).toBe("0");
  expect(
    await sql(
      `SELECT email_recovery, email_recovery_requires_verification FROM g_user WHERE user_id='${userId}'`,
    ),
  ).toBe("t|f");
  expect((await run("restore")).exitCode).not.toBe(0);
  expect(await adminCount()).toBe("0");

  await page.goto(gamma.url);
  await expect(page).toHaveURL(/\/login/);
  const restarted = await startMockGamma(env, {
    waitForAdminCredentials: false,
    waitForBootstrapApiKeys: false,
  });
  try {
    await useAnotherVirtualAuthenticator(page);
    await startPasskeyRecovery(page, restarted.url, env, operator, email);
    await addPasskey(page, "Replacement device");
    await expect(
      page.getByRole("heading", { name: "You're all set" }),
    ).toBeVisible();
    expect(await sql("SELECT count(*) FROM g_admin_user")).toBe("0");
    expect(await sql("SELECT count(*) FROM g_user WHERE cid='admin'")).toBe(
      "0",
    );
    await page.getByRole("button", { name: "Continue to signing in" }).click();
    await expect(page).toHaveURL(/\/login/);
    const restored = await run("restore");
    expect(restored.exitCode, restored.stderr).toBe(0);
    expect(await adminCount()).toBe("1");
    await signInWithPasskey(page);
    await expect(
      page.getByRole("link", { name: "Admins", exact: true }),
    ).toBeVisible();
  } finally {
    await stopGammaInstance(restarted);
  }

  const old = await browser.newContext({
    ignoreHTTPSErrors: true,
    storageState: oldSession,
  });
  try {
    const stale = await old.newPage();
    await stale.goto(gamma.url + "/users");
    await expect(stale).toHaveURL(/\/login/);
  } finally {
    await old.close();
  }
});

test("partial sign-in and setup sessions cannot change security or authorize clients", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    "Partial auth probe",
  );
  const { key } = await enableTotp(page, gamma.url);
  await logout(page);
  await rawPassword(page, gamma.url);
  await expect(page).toHaveURL(/\/login\/totp/);
  const csrf = await csrfTokenOf(
    page.getByLabel("Six digit code", { exact: true }),
  );
  const blocked = ["DisableTotp", "EnableEmailRecovery", "CreateRecoveryKey"];
  for (const method of blocked) {
    const r = await rpc(page, gamma.url, `SignInMethodsService/${method}`);
    expect(await rpcRedirect(r), method).toContain("/login/totp");
  }
  const register = await page.request.post(`${gamma.url}/webauthn/register`, {
    form: { _csrf: csrf },
    maxRedirects: 0,
  });
  expect(register.status()).toBe(302);
  expect(register.headers()["location"]).toContain("/login/totp");
  const noCsrf = await page.request.post(`${gamma.url}/login/totp`, {
    form: { code: "123456" },
    maxRedirects: 0,
  });
  expect(noCsrf.status()).toBe(403);
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const recovery = await ctx.newPage();
    await recovery.goto(`${gamma.url}/login/recovery`);
    await recovery.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
    await recovery.getByLabel("Recovery key", { exact: true }).fill(key);
    await recovery
      .getByRole("button", { name: "Continue", exact: true })
      .click();
    await expect(recovery).toHaveURL(/\/sign-in-setup/);
    await expect(
      recovery.getByLabel("Password", { exact: true }),
    ).toBeVisible();
    for (const method of blocked) {
      const r = await rpc(
        recovery,
        gamma.url,
        `SignInMethodsService/${method}`,
      );
      expect(await rpcRedirect(r), method).toContain("/sign-in-setup");
    }
    const url = new URL("/oauth2/authorize", gamma.url);
    url.search = new URLSearchParams({
      response_type: "code",
      client_id: client.clientId,
      redirect_uri: client.redirectUri,
      scope: "openid profile email",
      state: "setup",
    }).toString();
    await recovery.goto(url.toString());
    await expect(recovery).toHaveURL(/\/sign-in-setup/);
  } finally {
    await ctx.close();
  }
});

for (const { wrongOrigin, scenario, checkFlags } of [
  {
    wrongOrigin: false,
    scenario: "without user verification",
    checkFlags: (flags: number) => {
      expect(flags & 4).toBe(0);
    },
  },
  {
    wrongOrigin: true,
    scenario: "with wrong origin",
    checkFlags: () => undefined,
  },
])
  test(`the server rejects WebAuthn registration ${scenario}`, async ({
    page,
    gamma,
  }) => {
    await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
    await page.goto(`${gamma.url}/me/security`);
    const verifier = await page.context().newCDPSession(page);
    await verifier.send("WebAuthn.enable");
    await verifier.send("WebAuthn.addVirtualAuthenticator", {
      options: {
        protocol: "ctap2",
        transport: "internal",
        hasResidentKey: true,
        hasUserVerification: wrongOrigin,
        isUserVerified: wrongOrigin,
        automaticPresenceSimulation: true,
      },
    });
    await expect(
      page.getByRole("button", { name: "Add a passkey", exact: true }),
    ).toBeVisible();
    const token = await csrfToken(page.request, gamma.url);
    const results = await page.evaluate(
      async ({ wrongOrigin, token }) => {
        const headers: Record<string, string> = {
          "Content-Type": "application/json",
          "X-CSRF-TOKEN": token,
        };
        function decode(value: string) {
          return Uint8Array.from(
            atob(value.replace(/-/g, "+").replace(/_/g, "/")),
            (c) => c.charCodeAt(0),
          );
        }
        function encode(value: ArrayBuffer) {
          return btoa(String.fromCharCode(...new Uint8Array(value)))
            .replace(/=/g, "")
            .replace(/\+/g, "-")
            .replace(/\//g, "_");
        }
        async function attempt(wrongOrigin: boolean) {
          const raw = (await (
            await fetch("/webauthn/register/options", {
              method: "POST",
              headers,
            })
          ).json()) as Omit<
            PublicKeyCredentialCreationOptions,
            "challenge" | "user"
          > & {
            challenge: string;
            user: { id: string; name: string; displayName: string };
            authenticatorSelection: AuthenticatorSelectionCriteria;
          };
          const options = {
            ...raw,
            challenge: decode(raw.challenge),
            user: { ...raw.user, id: decode(raw.user.id) },
            excludeCredentials: [],
            authenticatorSelection: {
              ...raw.authenticatorSelection,
              userVerification: wrongOrigin ? "required" : "discouraged",
            },
          } as PublicKeyCredentialCreationOptions;
          const credential = (await navigator.credentials.create({
            publicKey: options,
          })) as PublicKeyCredential;
          const r = credential.response as AuthenticatorAttestationResponse;
          let clientDataJSON = encode(r.clientDataJSON);
          if (wrongOrigin) {
            const data = JSON.parse(
              new TextDecoder().decode(r.clientDataJSON),
            ) as { origin: string };
            data.origin = "https://evil.example";
            clientDataJSON = encode(
              new TextEncoder().encode(JSON.stringify(data)).buffer,
            );
          }
          const response = await fetch("/webauthn/register", {
            method: "POST",
            headers,
            body: JSON.stringify({
              publicKey: {
                credential: {
                  id: credential.id,
                  rawId: encode(credential.rawId),
                  response: {
                    attestationObject: encode(r.attestationObject),
                    clientDataJSON,
                    transports: r.getTransports(),
                  },
                  type: credential.type,
                  clientExtensionResults:
                    credential.getClientExtensionResults(),
                },
                label: "Must be rejected",
              },
            }),
          });
          return {
            status: response.status,
            text: await response.text(),
            flags: new DataView(r.getAuthenticatorData()).getUint8(32),
          };
        }
        return [await attempt(wrongOrigin)];
      },
      { wrongOrigin, token },
    );
    for (const result of results) {
      checkFlags(result.flags);
      expect(result.text).not.toContain('"success":true');
    }
    await page.reload();
    await expect(
      page.getByRole("row", { name: /Must be rejected/ }),
    ).toHaveCount(0);
  });

test("signing in again from a page left open works after every session was revoked", async ({
  page,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const token = await csrfToken(page.request, gamma.url);
  expect(
    await query(
      env.postgres,
      "UPDATE g_user SET sessions_revoked_at=clock_timestamp() WHERE cid='jhalpert'",
    ),
  ).toBe("UPDATE 1");
  const codesBefore = await signInCodeCount(gamma.url);
  const password = await page.request.post(`${gamma.url}/login`, {
    form: { _csrf: token, username: "jhalpert", password: "password1337" },
    maxRedirects: 0,
  });
  expect(password.status()).toBe(302);
  expect(password.headers()["location"]).not.toContain("/login?");
  await page.goto(gamma.url);
  await enterEmailCodeIfAsked(page, gamma.url, codesBefore);
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
});
