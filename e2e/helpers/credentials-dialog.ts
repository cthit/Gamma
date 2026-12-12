import type { Page } from "@playwright/test";

const actions = {
  "Reset sign-in": "Generate recovery link",
  "Reset client secret": "Generate new client secret",
  "Reset token": "Generate new token",
};

export async function confirmReset(page: Page, action: keyof typeof actions) {
  await page.getByRole("button", { name: action, exact: true }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: actions[action], exact: true })
    .click();
}
