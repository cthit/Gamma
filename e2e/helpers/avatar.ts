import { expect, type Page } from "@playwright/test";

export async function uploadAvatar(page: Page) {
  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: Buffer.from(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9l8AAAAASUVORK5CYII=",
      "base64",
    ),
  });
  await page
    .getByRole("button", { name: "Upload avatar", exact: true })
    .click();
  await expect(
    page.getByText("You have uploaded a new avatar", { exact: true }),
  ).toBeVisible();
}
