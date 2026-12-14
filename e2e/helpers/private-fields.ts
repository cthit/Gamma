import { expect, type Page } from "@playwright/test";

type Secret =
  | "recovery key"
  | "recovery link"
  | "authenticator app key"
  | "client secret"
  | "API key"
  | "authorization header";

export async function revealSecret(page: Page, name: Secret): Promise<string> {
  const field = page.getByRole("group", { name, exact: true });
  const button = field.getByRole("button", {
    name: "Show " + name,
    exact: true,
  });
  await expect(button).toBeVisible();
  const code = page
    .getByRole("dialog", { name, exact: true })
    .getByRole("code");
  await expect(code).toHaveCount(0);
  await button.click();
  await expect(code).toBeVisible();
  return (await code.innerText()).trim();
}
