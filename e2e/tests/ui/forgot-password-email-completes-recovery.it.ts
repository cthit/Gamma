import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import { waitForMailLink } from "../../helpers/mail";
import { rpc, rpcErrorCode } from "../../helpers/rpc";
import { defined } from "../../helpers/defined";

test("public password recovery follows the email, replaces the password, and rejects link replay", async ({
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
  await page.goto(link);
  await page.getByLabel("Password", { exact: true }).fill("New-password-1337");
  await page
    .getByLabel("Confirm password", { exact: true })
    .fill("New-password-1337");
  await page.getByRole("button", { name: "Reset password" }).click();
  await expect(page).toHaveURL(/\/login\?password-reset/);
  await page.getByLabel("Cid or email", { exact: true }).fill("dschrute");
  await page.getByLabel("Password", { exact: true }).fill("password1337");
  await page.getByRole("button", { name: "Login" }).click();
  await expect(page).toHaveURL(/\/login\?error/);
  await login(
    page,
    gamma.url,
    "dschrute",
    "New-password-1337",
    "Assistant Manager",
  );
  await logout(page);
  await page.goto(link);
  await expect(page.getByLabel("Password", { exact: true })).toHaveCount(0);
  await expect(
    page.getByText(/invalid|expired|already|not valid/i),
  ).toBeVisible();
  // A direct call must not bypass the invalid-link screen.
  const replay = await rpc(
    page,
    gamma.url,
    "PasswordResetService/FinishPasswordReset",
    {
      token: defined(
        new URL(link).searchParams.get("token"),
        "the token of the link",
      ),
      password: "Replay-password-1337",
      confirmPassword: "Replay-password-1337",
    },
  );
  expect(await rpcErrorCode(replay)).toBe("failed_precondition");
  await login(
    page,
    gamma.url,
    "dschrute",
    "New-password-1337",
    "Assistant Manager",
  );
});
