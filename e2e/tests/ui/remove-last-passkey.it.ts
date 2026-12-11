import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import { addPasskey, signInWithPasskey } from "../../helpers/passkeys";
import type { GammaEnvironment } from "../../gamma-setup";
import { adminCredentials } from "../../helpers/gamma";

async function sql(env: GammaEnvironment, query: string): Promise<string> {
  const result = await env.postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-At",
    "-c",
    query,
  ]);
  expect(result.exitCode).toBe(0);
  return result.stdout.trim();
}

const passkeyCount = async (env: GammaEnvironment, cid: string) =>
  Number(
    await sql(
      env,
      `SELECT count(*) FROM user_credentials c
       JOIN user_entities e ON c.user_entity_user_id = e.id
       JOIN g_user u ON e.name = u.user_id::text
       WHERE u.cid='${cid}'`,
    ),
  );

const userId = (env: GammaEnvironment, cid: string) =>
  sql(env, `SELECT user_id FROM g_user WHERE cid='${cid}'`);

async function promote(page: Page, baseUrl: string, id: string) {
  await page.goto(`${baseUrl}/admins`);
  // The page renders once its data is loaded.
  await expect(page.getByRole("table", { name: "Admins" })).toBeVisible();
  const boxes = page.getByRole("checkbox");
  const n = await boxes.count();
  for (let i = 0; i < n; i++) {
    const box = boxes.nth(i);
    if ((await box.getAttribute("name")) === id) await box.check();
  }
  await Promise.all([
    page.waitForResponse(
      (r) =>
        new URL(r.url()).pathname ===
        "/rpc/gamma.web.v1.AdminService/SetAdmins",
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);
  // Saving is done once the page has loaded who is an admin again.
  await expect(page.getByRole("button", { name: "Save" })).toBeEnabled();
}

async function submitPassword(page: Page, username: string, password: string) {
  await page.getByLabel("Cid or email", { exact: true }).fill(username);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await Promise.all([
    page.waitForURL((url) => url.pathname !== "/login", { timeout: 15000 }),
    page.getByRole("button", { name: "Login", exact: true }).click(),
  ]);
}

test("a user who removes their only passkey chooses a password to sign in with instead", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await page.goto(`${gamma.url}/me/security`);
  await addPasskey(page, "Phone");
  await expect(
    page.getByText("The passkey was added. You sign in with passkeys only."),
  ).toBeVisible();

  await page
    .getByRole("table", { name: "Your passkeys" })
    .getByRole("link", { name: "Remove" })
    .click();
  await expect(
    page.getByRole("heading", { name: "Remove your only passkey" }),
  ).toBeVisible();
  const submit = page.getByRole("button", {
    name: "Remove passkey and use password",
  });

  await page
    .getByLabel("New password", { exact: true })
    .fill("Brand-new-password-1");
  await page
    .getByLabel("Confirm new password", { exact: true })
    .fill("Something-else-1234");
  await submit.click();
  await expect(
    page.getByText("The passwords were not the same."),
  ).toBeVisible();
  expect(await passkeyCount(env, "pbeesly")).toBe(1);

  await page
    .getByLabel("New password", { exact: true })
    .fill("Brand-new-password-1");
  await page
    .getByLabel("Confirm new password", { exact: true })
    .fill("Brand-new-password-1");
  await submit.click();
  await expect(page).toHaveURL(/\/login\?security-changed/);
  expect(await passkeyCount(env, "pbeesly")).toBe(0);

  // The browser the password was chosen in isn't asked for an email code.
  await submitPassword(page, "pbeesly", "Brand-new-password-1");
  await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
  await page.goto(`${gamma.url}/me/security`);
  await expect(page.getByText("You have no passkeys yet.")).toBeVisible();
  await expect(page.getByRole("heading", { name: "Password" })).toBeVisible();

  const other = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const elsewhere = await other.newPage();
    await elsewhere.goto(`${gamma.url}/login`);
    await submitPassword(elsewhere, "pbeesly", "Brand-new-password-1");
    await expect(elsewhere).toHaveURL(/\/login\/email/);
  } finally {
    await other.close();
  }
});

test("an admin can remove their only passkey while another admin can still sign in", async ({
  page,
  browser,
  gamma,
  env,
}) => {
  const refused =
    "No admin would be able to sign in after this change, so it was not saved.";
  const other = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const jim = await other.newPage();
    await login(jim, gamma.url, "jhalpert", "password1337", "Big Tuna");
    await jim.goto(`${gamma.url}/me/security`);
    await addPasskey(jim, "Jim");
    await expect(jim.getByText("The passkey was added.")).toBeVisible();

    await login(
      page,
      gamma.url,
      adminCredentials(gamma).cid,
      adminCredentials(gamma).password,
      "admin",
    );
    await promote(page, gamma.url, await userId(env, "jhalpert"));
    await expect(page.getByText(refused)).toHaveCount(0);

    await page.goto(`${gamma.url}/me/security`);
    expect(await passkeyCount(env, adminCredentials(gamma).cid)).toBe(1);
    await page
      .getByRole("table", { name: "Your passkeys" })
      .getByRole("button", { name: "Remove" })
      .click();
    const confirm = page.getByRole("alertdialog");
    await expect(confirm).toContainText("Remove your only passkey");
    await confirm.getByRole("button", { name: "Remove" }).click();
    await expect(page).toHaveURL(/\/login\?security-changed/);
    expect(await passkeyCount(env, adminCredentials(gamma).cid)).toBe(0);

    // Jim is now the only admin who can sign in, so he keeps his passkey.
    await jim.goto(gamma.url);
    await logout(jim);
    await signInWithPasskey(jim);
    await jim.goto(`${gamma.url}/me/security`);
    await jim
      .getByRole("table", { name: "Your passkeys" })
      .getByRole("button", { name: "Remove" })
      .click();
    await jim
      .getByRole("alertdialog")
      .getByRole("button", { name: "Remove" })
      .click();
    await expect(jim.getByText(refused)).toBeVisible();
    expect(await passkeyCount(env, "jhalpert")).toBe(1);
  } finally {
    await other.close();
  }
});
