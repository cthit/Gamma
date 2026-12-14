import { currentTimeStep, totpCode } from "../helpers/totp";
import type { Page } from "@playwright/test";
import { csrfToken } from "../helpers/rpc";
import { sql } from "../helpers/sql";
import { test, expect } from "./fixture";
import {
  enterEmailCodeIfAsked,
  givePassword,
  login,
  logout,
} from "../helpers/auth";
import {
  signInCodeCount,
  waitForSignInCode,
  waitForMailLink,
  waitForRegistrationCode,
} from "../helpers/mail";
import { addPasskey, signInWithPasskey } from "../helpers/passkeys";
import {
  openRegistrationLink,
  giveRegistrationEmail,
  confirmRegistrationEmail,
} from "../helpers/registration";
import { uniqueEmail, uniqueCid } from "../helpers/strings";

test("a v18 browser stays trusted, a mailed code finishes sign-in and an existing reset link works once", async ({
  page,
  upgrade,
  env,
}) => {
  const { url } = upgrade.original;
  await givePassword(page, url, "pbeesly");
  await expect(page).toHaveURL(/\/login\/email$/);
  await enterEmailCodeIfAsked(page, url, 0, true);
  await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
  await logout(page);
  await page.goto(url + "/forgot-password");
  await page
    .getByLabel("Cid or Email", { exact: true })
    .fill("dschrute@example.org");
  await page.getByRole("button", { name: /reset|send/i }).click();
  const link = await waitForMailLink(
    env.gotify,
    url,
    "dschrute@example.org",
    "/forgot-password/finalize",
  );
  await givePassword(page, url, "jhalpert");
  await expect(page).toHaveURL(/\/login\/email$/);
  const input = page.getByLabel("Six digit code", { exact: true });
  await expect(input).toBeEditable();
  const code = await waitForSignInCode(url, 0, "jhalpert@example.org");
  await upgrade.restart();
  await input.fill(code);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  await logout(page);
  await givePassword(page, url, "pbeesly");
  await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
  expect(await signInCodeCount(url, "pbeesly@example.org")).toBe(1);
  await logout(page);
  await page.goto(link);
  const password = "Recovered-mail-1337";
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Reset password" }).click();
  await expect(page).toHaveURL(/\/login\?password-reset/);
  await login(page, url, "dschrute", password, "Assistant Manager");
  await logout(page);
  await page.goto(link);
  await expect(
    page.getByText(/invalid|expired|already|not valid/i),
  ).toBeVisible();
});

test("a passkey enrolled by v18 signs in and advances its counter after migration", async ({
  page,
  upgrade,
  env,
}) => {
  const { url } = upgrade.original;
  await login(page, url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(url + "/me/security");
  await addPasskey(page, "Upgrade phone");
  await expect(page).toHaveURL(/done=passkey-added/);
  await logout(page);
  const count = async () =>
    Number(
      await sql(
        env.postgres,
        "SELECT signature_count FROM user_credentials WHERE label='Upgrade phone'",
      ),
    );
  const before = await count();
  await upgrade.restart();
  await page.goto(url + "/login");
  await signInWithPasskey(page);
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  expect(await count()).toBeGreaterThan(before);
  await page.goto(url + "/me/security");
  await expect(
    page.getByRole("cell", { name: "Upgrade phone", exact: true }),
  ).toBeVisible();
});

test("an invitee can finish a v18 registration with the code and browser session from before the upgrade", async ({
  page,
  upgrade,
  env,
}) => {
  const { url } = upgrade.original;
  const { cid } = await openRegistrationLink(
    page,
    upgrade.original,
    env.gotify,
  );
  const email = uniqueEmail("upgrade");
  await giveRegistrationEmail(page, email);
  await waitForRegistrationCode(url, email);
  await upgrade.restart();
  await page.reload();
  await confirmRegistrationEmail(page, url, email);
  const nick = uniqueCid("nick");
  const password = "New-password-1337";
  await page.getByLabel("Nick", { exact: true }).fill(nick);
  await page.getByLabel("First name", { exact: true }).fill("Register");
  await page.getByLabel("Last name", { exact: true }).fill("Tester");
  await page.getByRole("radio", { name: /With a password/ }).check();
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page.getByLabel("I accept the user agreement", { exact: true }).check();
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page).toHaveURL(/\/login\?account-created/);
  await login(page, url, cid, password, nick);
});

async function enrollAuthenticator(page: Page, url: string) {
  await login(page, url, "pbeesly", "password1337", "Pam-Pam");
  await page.goto(url + "/me/security");
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();
  const secret = (
    await page
      .getByLabel("Key to enter in the app", { exact: true })
      .innerText()
  ).replace(/\s/g, "");
  const step = currentTimeStep();
  await page
    .getByLabel("Code from the app", { exact: true })
    .fill(totpCode(secret, step));
  await page.getByRole("button", { name: "Turn on" }).click();
  const key = (
    await page.getByLabel("Your recovery key", { exact: true }).innerText()
  ).trim();
  await page.getByRole("link", { name: "I have saved it" }).click();
  await page.getByLabel("Recovery key", { exact: true }).fill(key);
  await page.getByRole("button", { name: "Confirm" }).click();
  await expect(
    page.getByText("Your authenticator app is set up."),
  ).toBeVisible();
  await logout(page);
  return { key, secret, step };
}

async function useRecoveryKey(page: Page, url: string, key: string) {
  await page.goto(url + "/login/recovery");
  await page.getByLabel("Cid or email", { exact: true }).fill("pbeesly");
  await page.getByLabel("Recovery key", { exact: true }).fill(key);
  await page.getByRole("button", { name: "Continue" }).click();
}

test("v18 authenticator and recovery credentials remain usable and the last accepted time step stays consumed", async ({
  page,
  upgrade,
}) => {
  const { url } = upgrade.original;
  const { key, secret, step } = await enrollAuthenticator(page, url);
  await givePassword(page, url, "pbeesly");
  await expect(page).toHaveURL(/\/login\/totp/);
  const input = page.getByLabel("Six digit code", { exact: true });
  await expect(input).toBeEditable();
  await upgrade.restart();
  await input.fill(totpCode(secret, step));
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByText("That code wasn't right")).toBeVisible();
  await page
    .getByLabel("Six digit code", { exact: true })
    .fill(totpCode(secret, currentTimeStep() + 1));
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
  await logout(page);
  await useRecoveryKey(page, url, key);
  await expect(page).toHaveURL(/\/sign-in-setup/);
  await expect(page.getByLabel("Password", { exact: true })).toBeVisible();
});

test("recovery in progress on v18 can finish on the new version and retires the used key", async ({
  page,
  upgrade,
}) => {
  const { url } = upgrade.original;
  const { key } = await enrollAuthenticator(page, url);
  await useRecoveryKey(page, url, key);
  await expect(page).toHaveURL(/\/sign-in-setup/);
  await expect(page.getByLabel("Password", { exact: true })).toBeEditable();
  await upgrade.restart();
  await page.reload();
  const password = "Recovered-password-1337";
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Use a password" }).click();
  await page.getByRole("button", { name: "Continue to signing in" }).click();
  await expect(page).toHaveURL(/\/login\?sign-in-ready/);
  await login(page, url, "pbeesly", password, "Pam-Pam");
  await logout(page);
  await useRecoveryKey(page, url, key);
  await expect(page).toHaveURL(/\/login\/recovery\?error/);
});

type Step = () => Promise<void>;
const revocations: [string, (revoke: Step, upgrade: Step) => Step[]][] = [
  ["before", (revoke, upgrade) => [revoke, upgrade]],
  ["after", (revoke, upgrade) => [upgrade, revoke]],
];

for (const [revoked, order] of revocations) {
  test(`a v18 session revoked ${revoked} the upgrade cannot lend its authenticator code to a later password sign-in`, async ({
    page,
    upgrade,
    env,
  }) => {
    const { url } = upgrade.original;
    const { secret } = await enrollAuthenticator(page, url);
    await givePassword(page, url, "pbeesly");
    await expect(page).toHaveURL(/\/login\/totp/);
    await page
      .getByLabel("Six digit code", { exact: true })
      .fill(totpCode(secret, currentTimeStep() + 1));
    await page.getByRole("button", { name: "Continue" }).click();
    await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
    const token = await csrfToken(page.request, url);
    const revoke = async () => {
      expect(
        await sql(
          env.postgres,
          "UPDATE g_user SET sessions_revoked_at=clock_timestamp() WHERE cid='pbeesly'",
        ),
      ).toBe("UPDATE 1");
    };
    for (const step of order(revoke, () => upgrade.restart())) await step();

    const password = await page.request.post(`${url}/login`, {
      form: { _csrf: token, username: "pbeesly", password: "password1337" },
      maxRedirects: 0,
    });
    expect(password.status()).toBe(302);
    expect(password.headers()["location"]).not.toContain("/login?");
    await page.goto(url);
    await expect(page).toHaveURL(/\/login\/totp/);
    await expect(
      page.getByLabel("Six digit code", { exact: true }),
    ).toBeEditable();
  });
}
