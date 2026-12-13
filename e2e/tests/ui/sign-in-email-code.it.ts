import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import {
  enterEmailCodeIfAsked,
  givePassword,
  login,
  logout,
} from "../../helpers/auth";
import {
  signInCodeCount,
  waitForMailLink,
  waitForSignInCode,
} from "../../helpers/mail";
import { csrfTokenOf, formValuesOf, personWithText } from "../../helpers/a11y";
import { uniqueEmail } from "../../helpers/strings";
import {
  issueAdminRecoveryLink,
  saveSetupRecoveryKey,
  startAdminRecovery,
} from "../../helpers/admin-recovery";

function otherCode(code: string): string {
  return code === "000000" ? "111111" : "000000";
}

test("a password alone doesn't sign in an account without an authenticator app", async ({
  page,
  gamma,
}) => {
  const before = await signInCodeCount(gamma.url, "jhalpert@example.org");
  await givePassword(page, gamma.url, "jhalpert");

  await expect(page).toHaveURL(/\/login\/email$/);
  await expect(
    page.getByRole("heading", { name: "Check your email" }),
  ).toBeVisible();
  await expect(page.getByText("j***t@example.org")).toBeVisible();
  await expect(page.getByText("jhalpert@example.org")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "IT support" })).toHaveAttribute(
    "href",
    "mailto:ita@chalmers.it",
  );
  const code = await waitForSignInCode(
    gamma.url,
    before,
    "jhalpert@example.org",
  );

  for (const path of ["/", "/me/security", "/login/confirm"]) {
    const response = await page.request.get(`${gamma.url}${path}`, {
      maxRedirects: 0,
    });
    expect(response.status(), path).toBe(302);
    expect(response.headers()["location"], path).toContain("/login/email");
  }

  await page.reload();
  await expect(page.getByText("j***t@example.org")).toBeVisible();
  expect(await signInCodeCount(gamma.url, "jhalpert@example.org")).toBe(
    before + 1,
  );

  const wrong = otherCode(code);
  await page.getByLabel("Six digit code", { exact: true }).fill(wrong);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page).toHaveURL(/\/login\/email\?error/);
  await expect(page.getByText("That code wasn't right.")).toBeVisible();

  await page.getByLabel("Six digit code", { exact: true }).fill(code);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();

  const csrf = await csrfTokenOf(page.getByRole("button", { name: "Logout" }));
  const reused = await page.request.post(`${gamma.url}/login/email`, {
    form: { code, _csrf: csrf },
    maxRedirects: 0,
  });
  expect(reused.headers()["location"]).toContain("/login/email?expired");
});

test("a code mailed before an administrator corrected the address no longer signs in, and the next code goes to the corrected address", async ({
  page,
  gamma,
  browser,
}) => {
  const before = await signInCodeCount(gamma.url, "jhalpert@example.org");
  await givePassword(page, gamma.url, "jhalpert");
  await expect(page).toHaveURL(/\/login\/email$/);
  const outdated = await waitForSignInCode(
    gamma.url,
    before,
    "jhalpert@example.org",
  );

  const corrected = uniqueEmail("corrected");
  const context = await browser.newContext();
  const admin = await context.newPage();
  await login(
    admin,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );
  await admin.goto(`${gamma.url}/users`, { timeout: 30000 });
  await personWithText(admin, "jhalpert").getByRole("link").first().click();
  await admin.getByRole("button", { name: "Edit user" }).click();
  await admin.getByLabel("Email", { exact: true }).fill(corrected);
  await admin.getByRole("button", { name: "Save" }).click();
  await expect(admin.getByText("User updated")).toBeVisible();
  await context.close();

  const mailedToCorrected = await signInCodeCount(gamma.url, corrected);
  await page.getByLabel("Six digit code", { exact: true }).fill(outdated);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page).toHaveURL(/\/login\/email\?expired/);
  await expect(
    page.getByText("That code had expired, so we sent you a new one."),
  ).toBeVisible();
  await expect(page.getByText("j***t@example.org")).toHaveCount(0);
  const current = await waitForSignInCode(
    gamma.url,
    mailedToCorrected,
    corrected,
  );
  expect(await signInCodeCount(gamma.url, "jhalpert@example.org")).toBe(
    before + 1,
  );

  await page.getByLabel("Six digit code", { exact: true }).fill(current);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
});

test("the email step opened several times at once mails one code, and that code signs in", async ({
  page,
  gamma,
}) => {
  const before = await signInCodeCount(gamma.url, "jhalpert@example.org");
  await page.goto(`${gamma.url}/login`);
  await page.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
  await page.getByLabel("Password", { exact: true }).fill("password1337");
  const form = await formValuesOf(
    page.getByRole("button", { name: "Login", exact: true }),
  );
  const password = await page.request.post(`${gamma.url}/login`, {
    form,
    maxRedirects: 0,
  });
  expect(password.status()).toBe(302);
  expect(password.headers()["location"]).not.toContain("/login?");

  const loads = await Promise.all(
    [1, 2, 3, 4].map(() => page.request.get(`${gamma.url}/login/email`)),
  );
  expect(loads.map((load) => load.status())).toEqual([200, 200, 200, 200]);
  const code = await waitForSignInCode(
    gamma.url,
    before,
    "jhalpert@example.org",
  );

  await page.goto(`${gamma.url}/login/email`);
  await page.getByLabel("Six digit code", { exact: true }).fill(code);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  expect(await signInCodeCount(gamma.url, "jhalpert@example.org")).toBe(
    before + 1,
  );
});

test("a browser that entered the code is only remembered when it chooses to be", async ({
  page,
  browser,
  gamma,
}) => {
  const before = await signInCodeCount(gamma.url);
  await givePassword(page, gamma.url, "pbeesly");
  await enterEmailCodeIfAsked(page, gamma.url, before, true);
  await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
  await logout(page);

  await givePassword(page, gamma.url, "pbeesly");
  await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
  expect(await signInCodeCount(gamma.url)).toBe(before + 1);

  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const other = await context.newPage();
    const otherBefore = await signInCodeCount(gamma.url);
    await givePassword(other, gamma.url, "pbeesly");
    await expect(other).toHaveURL(/\/login\/email$/);
    const code = await waitForSignInCode(gamma.url, otherBefore);
    await expect(
      other.getByLabel("Don't ask for a code on this browser for 30 days", {
        exact: true,
      }),
    ).not.toBeChecked();
    await other.getByLabel("Six digit code", { exact: true }).fill(code);
    await other.getByRole("button", { name: "Continue", exact: true }).click();
    await expect(other.getByText("Hey, Pam-Pam!")).toBeVisible();
    await logout(other);

    await givePassword(other, gamma.url, "pbeesly");
    await expect(other).toHaveURL(/\/login\/email$/);
  } finally {
    await context.close();
  }
});

test("changing the password stops trusting the browsers that entered a code", async ({
  page,
  gamma,
}) => {
  const before = await signInCodeCount(gamma.url);
  await givePassword(page, gamma.url, "dschrute");
  await enterEmailCodeIfAsked(page, gamma.url, before, true);
  await expect(page.getByText("Hey, Assistant Manager!")).toBeVisible();

  await page.getByRole("button", { name: "Change password" }).click();
  await page
    .getByLabel("Current password", { exact: true })
    .fill("password1337");
  await page
    .getByLabel("New password", { exact: true })
    .fill("Changed-password-1337");
  await page
    .getByLabel("Confirm new password", { exact: true })
    .fill("Changed-password-1337");
  await page.getByRole("button", { name: "Save new password" }).click();
  await expect(page).toHaveURL(/\/login\?security-changed/);

  await page.getByLabel("Cid or email", { exact: true }).fill("dschrute");
  await page
    .getByLabel("Password", { exact: true })
    .fill("Changed-password-1337");
  await page.getByRole("button", { name: "Login", exact: true }).click();
  await expect(page).toHaveURL(/\/login\/email$/);
});

async function resetPassword(
  page: Page,
  gotify: Parameters<typeof waitForMailLink>[0],
  baseUrl: string,
  email: string,
  remember: boolean,
) {
  await page.goto(`${baseUrl}/forgot-password`);
  await page.getByLabel("Cid or Email", { exact: true }).fill(email);
  await page.getByRole("button", { name: /reset|send/i }).click();
  await page.goto(
    await waitForMailLink(gotify, baseUrl, email, "/forgot-password/finalize"),
  );
  await page
    .getByLabel("Password", { exact: true })
    .fill("Reset-password-1337");
  await page
    .getByLabel("Confirm password", { exact: true })
    .fill("Reset-password-1337");
  const checkbox = page.getByLabel(
    "Don't ask for an email code on this browser for 30 days",
    { exact: true },
  );
  await expect(checkbox).not.toBeChecked();
  if (remember) await checkbox.check();
  await page.getByRole("button", { name: "Reset password" }).click();
  await expect(page).toHaveURL(/\/login\?password-reset/);
  await page.getByLabel("Cid or email", { exact: true }).fill(email);
  await page
    .getByLabel("Password", { exact: true })
    .fill("Reset-password-1337");
  await Promise.all([
    page.waitForURL((url) => url.pathname !== "/login", { timeout: 15000 }),
    page.getByRole("button", { name: "Login", exact: true }).click(),
  ]);
}

test("resetting the password by email only remembers the browser when it chooses to be", async ({
  page,
  browser,
  env,
  gamma,
}) => {
  const before = await signInCodeCount(gamma.url);
  await resetPassword(page, env.gotify, gamma.url, "amartin@example.org", true);
  await expect(page.getByText("Hey, Pumpkin!")).toBeVisible();
  expect(await signInCodeCount(gamma.url)).toBe(before);

  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const other = await context.newPage();
    await resetPassword(
      other,
      env.gotify,
      gamma.url,
      "pbeesly@example.org",
      false,
    );
    await expect(other).toHaveURL(/\/login\/email$/);
  } finally {
    await context.close();
  }
});

test("a password set up through admin recovery signs in on that browser without the email", async ({
  page,
  browser,
  gamma,
}) => {
  const link = await issueAdminRecoveryLink(page, gamma, "jhalpert");

  const recovering = await browser.newContext({ ignoreHTTPSErrors: true });
  const elsewhere = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const user = await recovering.newPage();
    await startAdminRecovery(user, link);
    await saveSetupRecoveryKey(user);
    await user
      .getByLabel("Password", { exact: true })
      .fill("Recovered-password-1337");
    await user
      .getByLabel("Confirm password", { exact: true })
      .fill("Recovered-password-1337");
    await user.getByRole("button", { name: "Use a password" }).click();
    await user.getByRole("button", { name: "Continue to signing in" }).click();
    await expect(user).toHaveURL(/\/login\?sign-in-ready/);

    const before = await signInCodeCount(gamma.url);
    await user.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
    await user
      .getByLabel("Password", { exact: true })
      .fill("Recovered-password-1337");
    await user.getByRole("button", { name: "Login", exact: true }).click();
    await expect(user.getByText("Hey, Big Tuna!")).toBeVisible();
    expect(await signInCodeCount(gamma.url)).toBe(before);

    const other = await elsewhere.newPage();
    await other.goto(`${gamma.url}/login`);
    await other.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
    await other
      .getByLabel("Password", { exact: true })
      .fill("Recovered-password-1337");
    await other.getByRole("button", { name: "Login", exact: true }).click();
    await expect(other).toHaveURL(/\/login\/email$/);
  } finally {
    await recovering.close();
    await elsewhere.close();
  }
});
