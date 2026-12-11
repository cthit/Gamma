import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

test("cancelling setting up an authenticator app forgets its key", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();
  const key = page.getByLabel("Key to enter in the app", { exact: true });
  await expect(key).toBeVisible();
  const secret = (await key.innerText()).replace(/\s/g, "");
  expect(secret).not.toBe("");

  await page.getByRole("button", { name: "Cancel", exact: true }).click();
  await expect(page).toHaveURL(/\/me\/security$/);

  // Gamma no longer has a setup to show: the page sends the user back.
  await page.goto(`${gamma.url}/me/security/totp`);
  await expect(page).toHaveURL(/\/me\/security$/);
  await expect(
    page.getByRole("button", { name: "Set up an authenticator app" }),
  ).toBeVisible();
  expect(await page.content()).not.toContain(secret.slice(0, 8));

  // A new setup gets a new key.
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();
  await expect(key).toBeVisible();
  expect((await key.innerText()).replace(/\s/g, "")).not.toBe(secret);
});
