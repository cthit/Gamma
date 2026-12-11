import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { enterEmailCodeIfAsked } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { signInCodeCount } from "../../helpers/mail";
import { finishAdminSignIn } from "../../helpers/passkeys";
import { rpcJson } from "../../helpers/rpc";

interface Session {
  user?: {
    cid?: string;
    nick?: string;
    admin?: boolean;
    hasPassword?: boolean;
  };
  dataDeletionActionRequired?: unknown;
}

/** The session, as every page of the web interface asks for it, without a CSRF token. */
function session(page: Page, url: string): Promise<Session> {
  return rpcJson<Session>(page, url, "SessionService/GetSession");
}

async function givePassword(
  page: Page,
  url: string,
  cid: string,
  password: string,
) {
  await page.goto(`${url}/login`);
  await page.getByLabel("Cid or email", { exact: true }).fill(cid);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await Promise.all([
    page.waitForURL((u) => u.pathname !== "/login", { timeout: 15000 }),
    page.getByRole("button", { name: "Login", exact: true }).click(),
  ]);
}

test("a session that has only given the password learns nothing of the account until the email code", async ({
  page,
  gamma,
}) => {
  const codesBefore = await signInCodeCount(gamma.url);
  await givePassword(page, gamma.url, "jhalpert", "password1337");
  await expect(page).toHaveURL(/\/login\/email/);
  await expect(
    page.getByLabel("Six digit code", { exact: true }),
  ).toBeVisible();

  const signingIn = await session(page, gamma.url);
  expect(signingIn.user).toBeUndefined();
  expect(JSON.stringify(signingIn)).not.toContain("jhalpert");

  await enterEmailCodeIfAsked(page, gamma.url, codesBefore);
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  const signedIn = await session(page, gamma.url);
  expect(signedIn.user?.cid).toBe("jhalpert");
  expect(signedIn.user?.admin ?? false).toBe(false);
});

test("an admin who has only given the password is neither signed in nor an admin until the passkey", async ({
  page,
  gamma,
}) => {
  const admin = adminCredentials(gamma);
  await givePassword(page, gamma.url, admin.cid, admin.password);
  await expect(page).toHaveURL(/\/login\/confirm/);
  await expect(
    page.getByRole("heading", { name: "Add a passkey to continue" }),
  ).toBeVisible();

  const signingIn = await session(page, gamma.url);
  expect(signingIn.user).toBeUndefined();
  expect(signingIn.dataDeletionActionRequired).toBeUndefined();
  expect(JSON.stringify(signingIn)).not.toContain(admin.cid);

  // Nor is it an admin to any page or call.
  await page.goto(`${gamma.url}/activation-codes`);
  await expect(page).toHaveURL(/\/login\/confirm/);

  await finishAdminSignIn(page);
  await expect(page.getByText("Hey, admin!")).toBeVisible();
  const signedIn = await session(page, gamma.url);
  expect(signedIn.user?.cid).toBe(admin.cid);
  expect(signedIn.user?.admin).toBe(true);
});
