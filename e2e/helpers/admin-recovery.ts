import { revealSecret } from "./private-fields";
import { confirmReset } from "./credentials-dialog";
import { expect, type Page } from "@playwright/test";
import type { GammaInstance } from "../gamma-setup";
import { login } from "./auth";
import { articleByHeading, personWithText } from "./a11y";
import { saveRecoveryKey } from "./recovery-key";
import { adminCredentials } from "./gamma";

export async function issueAdminRecoveryLink(
  page: Page,
  gamma: GammaInstance,
  cid: string,
): Promise<string> {
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );
  await page.goto(`${gamma.url}/users`);
  await personWithText(page, cid).getByRole("link").first().click();
  const article = articleByHeading(page, "How the user signs in");
  await confirmReset(page, "Reset sign-in");
  await expect(
    article.getByRole("button", { name: "Copy recovery link" }),
  ).toBeVisible();
  const link = new URL(await revealSecret(page, "recovery link"));
  return `${gamma.url}${link.pathname}${link.search}`;
}

export async function startAdminRecovery(
  page: Page,
  link: string,
): Promise<void> {
  await page.goto(link);
  await page
    .getByRole("button", { name: "Set up new sign-in credentials" })
    .click();
  await expect(page).toHaveURL(/\/sign-in-setup$/);
}

export async function saveSetupRecoveryKey(page: Page): Promise<string> {
  await expect(
    page.getByRole("heading", { name: "First, save a new recovery key" }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Create a recovery key" }).click();
  const key = await saveRecoveryKey(page);
  await expect(page).toHaveURL(/\/sign-in-setup$/);
  await expect(
    page.getByRole("button", { name: "Use a password" }),
  ).toBeVisible();
  return key;
}
