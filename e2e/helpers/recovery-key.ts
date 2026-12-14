import { revealSecret } from "./private-fields";
import { expect, type Page } from "@playwright/test";

export async function saveRecoveryKey(page: Page): Promise<string> {
  await expect(
    page.getByRole("heading", { name: "Save your recovery key" }),
  ).toBeVisible();
  const key = await revealSecret(page, "recovery key");
  expect(key.replace(/\s/g, "")).toHaveLength(64);

  await page.getByRole("link", { name: "I have saved it" }).click();
  await expect(
    page.getByRole("heading", { name: "Type your recovery key" }),
  ).toBeVisible();
  await page.getByLabel("Recovery key", { exact: true }).fill(key);
  await page.getByRole("button", { name: "Confirm" }).click();
  return key;
}
