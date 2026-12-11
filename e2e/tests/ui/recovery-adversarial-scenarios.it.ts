import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import {
  issueAdminRecoveryLink,
  saveSetupRecoveryKey,
  startAdminRecovery,
} from "../../helpers/admin-recovery";
import { csrfToken, rpc, rpcRedirect, rpcWith } from "../../helpers/rpc";
import { saveRecoveryKey } from "../../helpers/recovery-key";
import { waitForMailLink } from "../../helpers/mail";
import type { GammaEnvironment, GammaInstance } from "../../gamma-setup";
import type { Page } from "@playwright/test";
import { defined } from "../../helpers/defined";

async function sql(env: GammaEnvironment, statement: string) {
  const result = await env.postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-v",
    "ON_ERROR_STOP=1",
    "-At",
    "-c",
    statement,
  ]);
  expect(result.exitCode, result.stderr).toBe(0);
  return result.stdout.trim();
}

async function setPassword(page: Page, password = "Recovered-password-1337") {
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Use a password" }).click();
  await expect(
    page.getByRole("heading", { name: "You're all set" }),
  ).toBeVisible();
}

async function finishSetup(page: Page) {
  await saveSetupRecoveryKey(page);
  await setPassword(page);
  await page.getByRole("button", { name: "Continue to signing in" }).click();
  await expect(page).toHaveURL(/\/login\?sign-in-ready/);
}

/** Goes on to confirming a new recovery key, and returns the key. */
async function reachRecoveryKeyConfirmation(user: Page): Promise<string> {
  await user.getByRole("button", { name: "Create a recovery key" }).click();
  const key = (
    await user.getByLabel("Your recovery key", { exact: true }).innerText()
  ).trim();
  await user.getByRole("link", { name: "I have saved it" }).click();
  return key;
}

for (const { stage, reach, shown } of [
  {
    stage: "setup page",
    reach: () => Promise.resolve(""),
    shown: (user: Page) =>
      user.getByRole("button", { name: "Create a recovery key" }),
  },
  {
    stage: "recovery key confirmation",
    reach: reachRecoveryKeyConfirmation,
    shown: (user: Page) => user.getByLabel("Recovery key", { exact: true }),
  },
]) {
  test(`a second admin recovery revokes the unfinished ${stage} and cannot be overwritten by it`, async ({
    page,
    browser,
    gamma,
    env,
  }) => {
    const firstLink = await issueAdminRecoveryLink(page, gamma, "jhalpert");
    const context = await browser.newContext({ ignoreHTTPSErrors: true });
    try {
      const user = await context.newPage();
      await startAdminRecovery(user, firstLink);
      const key = await reach(user);
      await expect(shown(user)).toBeVisible();
      // Taken while the setup is still allowed.
      const csrf = await csrfToken(user.request, gamma.url);
      await logout(page);
      const newLink = await issueAdminRecoveryLink(page, gamma, "jhalpert");
      expect(newLink).not.toBe(firstLink);
      for (const [method, body] of [
        [
          "SetSignInSetupPassword",
          {
            newPassword: "Stale-password-1337",
            confirmPassword: "Stale-password-1337",
          },
        ],
        ["ConfirmSignInSetupRecoveryKey", { recoveryKey: key }],
        ["FinishSignInSetup", {}],
      ] as const) {
        const response = await rpcWith(
          user.request,
          gamma.url,
          `SignInSetupService/${method}`,
          body,
          { csrf: false, headers: { "X-CSRF-TOKEN": csrf } },
        );
        expect(response.ok(), method).toBe(false);
      }
      expect(
        await sql(
          env,
          "SELECT password IS NULL, email_recovery, email_recovery_requires_verification FROM g_user WHERE cid='jhalpert'",
        ),
      ).toBe("t|f|t");
      expect(
        await sql(
          env,
          "SELECT COUNT(*) FROM g_user_recovery_key WHERE user_id=(SELECT user_id FROM g_user WHERE cid='jhalpert')",
        ),
      ).toBe("0");
      await user.goto(`${gamma.url}/login`);
      await expect(user.getByRole("button", { name: "Login" })).toBeVisible();
      await startAdminRecovery(user, newLink);
      await finishSetup(user);
      await login(
        user,
        gamma.url,
        "jhalpert",
        "Recovered-password-1337",
        "Big Tuna",
      );
    } finally {
      await context.close();
    }
  });
}

test("opening or scanning an admin recovery link does not consume it and responses prevent caching and referrer leakage", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  const link = await issueAdminRecoveryLink(page, gamma, "jhalpert");
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const user = await context.newPage();
    for (let i = 0; i < 3; i++) {
      const response = defined(await user.goto(link), "the page's response");
      expect(response.headers()["cache-control"]).toContain("no-store");
      expect(response.headers()["referrer-policy"]).toBe("no-referrer");
      await expect(
        user.getByRole("button", { name: "Set up new sign-in credentials" }),
      ).toBeVisible();
    }
    expect(
      await sql(
        env,
        "SELECT COUNT(*) FROM g_password_reset WHERE admin_recovery",
      ),
    ).toBe("1");
    await user
      .getByRole("button", { name: "Set up new sign-in credentials" })
      .click();
    await expect(user).toHaveURL(/\/sign-in-setup$/);
    expect(
      await sql(
        env,
        "SELECT COUNT(*) FROM g_password_reset WHERE admin_recovery",
      ),
    ).toBe("0");
  } finally {
    await context.close();
  }
});

test("recovery key rotation rejects the previous key and a second redemption revokes the earlier setup session", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await page.getByRole("button", { name: "Turn off email recovery" }).click();
  const oldKey = await saveRecoveryKey(page);
  await expect(
    page.getByText("Email recovery is off. Keep", { exact: false }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Create a new recovery key" }).click();
  const key = await saveRecoveryKey(page);
  await expect(
    page.getByText("Your new recovery key was saved."),
  ).toBeVisible();
  expect(key).not.toBe(oldKey);
  await logout(page);
  await page.goto(`${gamma.url}/login/recovery`);
  await page.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
  await page.getByLabel("Recovery key", { exact: true }).fill(oldKey);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page).toHaveURL(/\/login\/recovery\?error/);
  await page.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
  await page.getByLabel("Recovery key", { exact: true }).fill(key);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page).toHaveURL(/\/sign-in-setup$/);
  await expect(
    page.getByRole("button", { name: "Create a recovery key" }),
  ).toBeVisible();
  // Taken while the setup is still allowed.
  const csrf = await csrfToken(page.request, gamma.url);
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const other = await context.newPage();
    await other.goto(`${gamma.url}/login/recovery`);
    await other.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
    await other.getByLabel("Recovery key", { exact: true }).fill(key);
    await other.getByRole("button", { name: "Continue", exact: true }).click();
    await expect(other).toHaveURL(/\/sign-in-setup$/);
    const stale = await rpcWith(
      page.request,
      gamma.url,
      "SignInSetupService/SetSignInSetupPassword",
      {
        newPassword: "Stale-password-1337",
        confirmPassword: "Stale-password-1337",
      },
      { csrf: false, headers: { "X-CSRF-TOKEN": csrf } },
    );
    expect(await rpcRedirect(stale)).toBe("/login?sign-in-setup-expired");
    await finishSetup(other);
    await login(
      other,
      gamma.url,
      "jhalpert",
      "Recovered-password-1337",
      "Big Tuna",
    );
    await logout(other);
    await other.goto(`${gamma.url}/login/recovery`);
    await other.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
    await other.getByLabel("Recovery key", { exact: true }).fill(key);
    await other.getByRole("button", { name: "Continue", exact: true }).click();
    await expect(other).toHaveURL(/\/login\/recovery\?error/);
  } finally {
    await context.close();
  }
});

interface EmailChangeScenario {
  page: Page;
  user: Page;
  gamma: GammaInstance;
  env: GammaEnvironment;
  confirmation: string;
}

async function signInAsAnotherAccount({
  user,
  gamma,
}: EmailChangeScenario): Promise<void> {
  await logout(user);
  await login(user, gamma.url, "pbeesly", "password1337", "Pam-Pam");
}

/** The account's own user can still confirm the change afterwards. */
async function confirmAsTheUser({
  user,
  gamma,
  confirmation,
}: EmailChangeScenario): Promise<void> {
  await logout(user);
  await login(
    user,
    gamma.url,
    "jhalpert",
    "Recovered-password-1337",
    "Big Tuna",
  );
  await user.goto(confirmation);
  await user.getByRole("button", { name: "Confirm new email" }).click();
  await expect(user.getByText("Your email has been changed")).toBeVisible();
}

async function expireTheLink({ env }: EmailChangeScenario): Promise<void> {
  await sql(
    env,
    "UPDATE g_email_change SET created_at=now() - interval '61 minutes'",
  );
}

async function recoverAgain({
  page,
  user,
  gamma,
}: EmailChangeScenario): Promise<void> {
  await logout(page);
  const freshLink = await issueAdminRecoveryLink(page, gamma, "jhalpert");
  await user.goto(`${gamma.url}/login`);
  await expect(user.getByRole("button", { name: "Login" })).toBeVisible();
  await startAdminRecovery(user, freshLink);
  await finishSetup(user);
  await login(
    user,
    gamma.url,
    "jhalpert",
    "Recovered-password-1337",
    "Big Tuna",
  );
}

for (const { scenario, interfere, afterwards } of [
  {
    scenario: "another account",
    interfere: signInAsAnotherAccount,
    afterwards: confirmAsTheUser,
  },
  {
    scenario: "expired link",
    interfere: expireTheLink,
    afterwards: () => Promise.resolve(),
  },
  {
    scenario: "a second admin recovery",
    interfere: recoverAgain,
    afterwards: () => Promise.resolve(),
  },
]) {
  test(`an unverified recovered email stays protected against ${scenario}`, async ({
    page,
    browser,
    gamma,
    env,
  }) => {
    const link = await issueAdminRecoveryLink(page, gamma, "jhalpert");
    const context = await browser.newContext({ ignoreHTTPSErrors: true });
    try {
      const user = await context.newPage();
      await startAdminRecovery(user, link);
      await finishSetup(user);
      await login(
        user,
        gamma.url,
        "jhalpert",
        "Recovered-password-1337",
        "Big Tuna",
      );
      await user.getByRole("button", { name: "Change email" }).click();
      const newEmail = "current.address@example.org";
      await user.getByLabel("New email", { exact: true }).fill(newEmail);
      await user
        .getByLabel("Current password", { exact: true })
        .fill("Recovered-password-1337");
      await user
        .getByRole("button", { name: "Send confirmation link" })
        .click();
      await expect(user.getByText("We sent a confirmation link")).toBeVisible();
      const confirmation = await waitForMailLink(
        env.gotify,
        gamma.url,
        newEmail,
        "/me/confirm-email",
      );
      const token = defined(
        new URL(confirmation).searchParams.get("token"),
        "the token of the link",
      );
      const steps = { page, user, gamma, env, confirmation };
      await interfere(steps);
      await user.goto(confirmation);
      await expect(
        user.getByRole("button", { name: "Confirm new email" }),
      ).toHaveCount(0);
      const forged = await rpc(
        user,
        gamma.url,
        "MeService/ConfirmEmailChange",
        { token },
      );
      expect(forged.status()).toBeLessThan(500);
      expect(forged.ok()).toBe(false);
      expect(
        await sql(
          env,
          "SELECT email, email_recovery, email_recovery_requires_verification FROM g_user WHERE cid='jhalpert'",
        ),
      ).toBe("jhalpert@example.org|f|t");
      await afterwards(steps);
    } finally {
      await context.close();
    }
  });
}
