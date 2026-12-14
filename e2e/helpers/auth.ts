import { expect, type Page } from "@playwright/test";
import { signInCodeCount, waitForSignInCode } from "./mail";
import { finishAdminSignIn, signInWithSavedPasskey } from "./passkeys";

export async function enterEmailCodeIfAsked(
  page: Page,
  baseUrl: string,
  codesBefore: number,
  remember = false,
): Promise<void> {
  if (new URL(page.url()).pathname !== "/login/email") return;
  const code = await waitForSignInCode(baseUrl, codesBefore);
  await page.getByLabel("Six digit code", { exact: true }).fill(code);
  if (remember) {
    await page
      .getByLabel("Don't ask for a code on this browser for 30 days", {
        exact: true,
      })
      .check();
  }
  await Promise.all([
    page.waitForURL((url) => url.pathname !== "/login/email", {
      timeout: 15000,
    }),
    page.getByRole("button", { name: "Continue", exact: true }).click(),
  ]);
}

export async function signInWithPassword(
  page: Page,
  baseUrl: string,
  username: string,
  password: string,
): Promise<void> {
  const codesBefore = await signInCodeCount(baseUrl);
  await submitPassword(page, username, password);
  await enterEmailCodeIfAsked(page, baseUrl, codesBefore);
}

export async function givePassword(page: Page, baseUrl: string, cid: string) {
  await page.goto(`${baseUrl}/login`);
  await submitPassword(page, cid, "password1337");
}

async function submitPassword(page: Page, username: string, password: string) {
  await page.getByLabel("Cid or email", { exact: true }).fill(username);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await Promise.all([
    page.waitForURL((url) => url.pathname !== "/login", { timeout: 15000 }),
    page.getByRole("button", { name: "Login", exact: true }).click(),
  ]);
}

export async function login(
  page: Page,
  baseUrl: string,
  username: string,
  password: string,
  expectedNick?: string,
): Promise<void> {
  if (await signInWithSavedPasskey(page, baseUrl, username)) {
    if (expectedNick) {
      await expect(page.getByText(`Hey, ${expectedNick}!`)).toBeVisible({
        timeout: 10000,
      });
    }
    return;
  }

  await page.goto(baseUrl, { timeout: 60000 });
  await expect(page.getByRole("heading", { name: "Gamma" })).toBeVisible({
    timeout: 60000,
  });

  await signInWithPassword(page, baseUrl, username, password);

  if (new URL(page.url()).pathname === "/login/confirm") {
    await finishAdminSignIn(page, baseUrl, username);
  }

  if (expectedNick) {
    await expect(page.getByText(`Hey, ${expectedNick}!`)).toBeVisible({
      timeout: 10000,
    });
  }
}

export async function logout(page: Page): Promise<void> {
  await page.getByRole("button", { name: "Logout" }).click();
  await expect(page.getByLabel("Cid or email", { exact: true })).toBeVisible({
    timeout: 10000,
  });
}
