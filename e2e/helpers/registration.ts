import type { Page } from "@playwright/test";
import { expect } from "./test-fixtures";
import { login, logout } from "./auth";
import { rowWithText } from "./a11y";
import { uniqueCid } from "./strings";
import { waitForMailLink, waitForRegistrationCode } from "./mail";

interface Gamma {
  url: string;
  adminCid?: string;
  adminPassword?: string;
}

/** Allows a new cid, activates it and opens the registration link mailed to it. */
export async function openRegistrationLink(
  page: Page,
  gamma: Gamma,
  gotify: Parameters<typeof waitForMailLink>[0],
): Promise<{ cid: string; link: string }> {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );
  const cid = uniqueCid("reg").slice(0, 10);
  await page.goto(`${gamma.url}/allow-list`, { timeout: 30000 });
  await page.getByLabel("Cid", { exact: true }).fill(cid);
  await Promise.all([
    // The form updates this same URL; wait for persistence before logging out.
    expect(rowWithText(page, cid)).toBeVisible({ timeout: 15000 }),
    page.getByRole("button", { name: "Active", exact: true }).click(),
  ]);
  await logout(page);

  await page.goto(`${gamma.url}/activate-cid`, { timeout: 30000 });
  await page.getByLabel("Cid", { exact: true }).fill(cid);
  await Promise.all([
    page.waitForURL("**/email-sent", { timeout: 20000 }),
    page.getByRole("button", { name: "Activate cid" }).click(),
  ]);
  await expect(
    page.getByText("An email should be sent to your student email"),
  ).toBeVisible({ timeout: 10000 });

  const link = await waitForMailLink(
    gotify,
    gamma.url,
    `${cid}@chalmers.se`,
    "/register",
  );
  await page.goto(link, { timeout: 30000 });
  return { cid, link };
}

/** Gives the email on the registration's first page, and waits for the code page. */
export async function giveRegistrationEmail(
  page: Page,
  email: string,
): Promise<void> {
  await expect(
    page.getByRole("heading", { name: "Create your account" }),
  ).toBeVisible();
  await page.getByLabel("Non student email", { exact: true }).fill(email);
  await Promise.all([
    page.waitForURL("**/register/confirm-email", { timeout: 15000 }),
    page.getByRole("button", { name: "Send code" }).click(),
  ]);
  await expect(page.getByText(email, { exact: true })).toBeVisible();
}

/** Enters the code mailed to the email, and waits for the rest of the registration form. */
export async function confirmRegistrationEmail(
  page: Page,
  baseUrl: string,
  email: string,
  after = 0,
): Promise<void> {
  await page
    .getByLabel("Six digit code", { exact: true })
    .fill(await waitForRegistrationCode(baseUrl, email, after));
  await page.getByRole("button", { name: "Confirm email" }).click();
  await expect(page.getByText("Finish setting up your account")).toBeVisible({
    timeout: 10000,
  });
}
