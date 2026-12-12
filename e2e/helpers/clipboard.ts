import {
  expect,
  type BrowserContext,
  type Locator,
  type Page,
} from "@playwright/test";

export async function allowClipboard(context: BrowserContext, origin: string) {
  await context.grantPermissions(["clipboard-read", "clipboard-write"], {
    origin,
  });
}

export async function expectCopies(
  page: Page,
  button: Locator,
  expected: string,
) {
  await expect(button).toBeVisible();
  await button.click();
  await expect(button).toHaveText("Copied", { timeout: 5000 });
  expect(await page.evaluate("navigator.clipboard.readText()")).toBe(expected);
  await expect(button).toHaveText("Copy", { timeout: 5000 });
}
