import type { Locator, Page } from "@playwright/test";

const actions = {
  "Reset sign-in": "Generate recovery link",
  "Reset client secret": "Generate new client secret",
  "Reset token": "Generate new token",
};

export async function confirmReset(page: Page, action: keyof typeof actions) {
  await confirmAction(
    page,
    page.getByRole("button", { name: action, exact: true }),
    actions[action],
  );
}

export async function confirmAction(
  page: Page,
  trigger: Locator,
  action: string,
) {
  await trigger.click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: action, exact: true })
    .click();
}
