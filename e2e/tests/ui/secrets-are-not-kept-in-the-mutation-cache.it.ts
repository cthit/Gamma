import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { waitForMailLink } from "../../helpers/mail";
import { mutationCache } from "../../helpers/query-cache";
import { defined } from "../../helpers/defined";

// Passwords, reset tokens and other secrets are only sent, never kept in the page: TanStack Query
// keeps the request of a mutation, and its answer, for minutes after its form is gone, also once
// it failed. So after a refused call, the mutation cache holds its failure and nothing it sent.

/** Asserts that the mutation cache holds a failed call, and none of `secrets`. */
async function expectFailureWithoutSecrets(page: Page, secrets: string[]) {
  const { statuses, strings } = await mutationCache(page);
  expect(statuses).toContain("error");
  expect(
    strings.filter((string) =>
      secrets.some((secret) => string.includes(secret)),
    ),
  ).toEqual([]);
}

test("a refused password change keeps no password in the page", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await page.getByRole("button", { name: "Change password" }).click();
  // The current password is right, but the new ones differ.
  await page
    .getByLabel("Current password", { exact: true })
    .fill("password1337");
  await page
    .getByLabel("New password", { exact: true })
    .fill("New-password-1337");
  await page
    .getByLabel("Confirm new password", { exact: true })
    .fill("Other-password-1337");
  await page.getByRole("button", { name: "Save new password" }).click();
  await expect(page.getByText("Passwords were not the same")).toBeVisible();

  await expectFailureWithoutSecrets(page, [
    "password1337",
    "New-password-1337",
    "Other-password-1337",
  ]);
});

test("a refused password reset keeps neither the token nor a password in the page", async ({
  page,
  env,
  gamma,
}) => {
  await page.goto(`${gamma.url}/forgot-password`);
  await page
    .getByLabel("Cid or Email", { exact: true })
    .fill("dschrute@example.org");
  await page.getByRole("button", { name: /reset|send/i }).click();
  const link = await waitForMailLink(
    env.gotify,
    gamma.url,
    "dschrute@example.org",
    "/forgot-password/finalize",
  );
  const token = defined(
    new URL(link).searchParams.get("token"),
    "the token of the link",
  );
  await page.goto(link);
  await page.getByLabel("Password", { exact: true }).fill("New-password-1337");
  await page
    .getByLabel("Confirm password", { exact: true })
    .fill("Other-password-1337");
  await page.getByRole("button", { name: "Reset password" }).click();
  await expect(page.getByRole("alert")).toContainText(
    "Please properly confirm password",
  );

  await expectFailureWithoutSecrets(page, [
    token,
    "New-password-1337",
    "Other-password-1337",
  ]);
});
