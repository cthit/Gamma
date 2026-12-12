import { confirmAction } from "../../helpers/credentials-dialog";
import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import { issueAdminRecoveryLink } from "../../helpers/admin-recovery";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { addPasskey, signInWithPasskey } from "../../helpers/passkeys";
import { rpc, rpcJson } from "../../helpers/rpc";
import type { GammaEnvironment } from "../../gamma-setup";
import { adminCredentials } from "../../helpers/gamma";

const refused =
  "No admin would be able to sign in after this change, so it was not saved.";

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

const userId = (env: GammaEnvironment, cid: string) =>
  sql(env, `SELECT user_id FROM g_user WHERE cid='${cid}'`);

const isAdmin = async (env: GammaEnvironment, cid: string) =>
  (await sql(
    env,
    `SELECT count(*) FROM g_admin_user a JOIN g_user u USING (user_id) WHERE u.cid='${cid}'`,
  )) === "1";

const usableAdmins = async (env: GammaEnvironment) =>
  Number(
    await sql(
      env,
      `SELECT count(*) FROM g_admin_user a JOIN g_user u USING (user_id)
       WHERE u.locked IS NOT TRUE AND EXISTS (
         SELECT 1 FROM user_entities e JOIN user_credentials c ON c.user_entity_user_id = e.id
         WHERE e.name = a.user_id::text)`,
    ),
  );

async function saveAdmins(
  page: Page,
  baseUrl: string,
  adminIds: string[],
): Promise<void> {
  await page.goto(`${baseUrl}/admins`);
  // The page renders once its data is loaded.
  await expect(page.getByRole("table", { name: "Admins" })).toBeVisible();
  const boxes = page.getByRole("checkbox");
  const n = await boxes.count();
  for (let i = 0; i < n; i++) {
    const box = boxes.nth(i);
    await box.setChecked(
      adminIds.includes((await box.getAttribute("name")) ?? ""),
    );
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

test("an admin can't hand over to an admin who has no way to sign in", async ({
  page,
  gamma,
  env,
}) => {
  // Revoking dwight's sign-in methods leaves him with only the handover link.
  const link = await issueAdminRecoveryLink(page, gamma, "dschrute");
  const dwight = await userId(env, "dschrute");
  const me = await userId(env, adminCredentials(gamma).cid);

  await saveAdmins(page, gamma.url, [dwight]);
  await expect(page.getByText(refused)).toBeVisible();

  expect(await isAdmin(env, adminCredentials(gamma).cid)).toBe(true);
  expect(await isAdmin(env, "dschrute")).toBe(false);

  // Promoting him while staying an admin is still fine.
  await saveAdmins(page, gamma.url, [me, dwight]);
  await expect(page).toHaveURL(/\/admins$/);
  await expect(page.getByText(refused)).toHaveCount(0);
  expect(await isAdmin(env, "dschrute")).toBe(true);
  expect(link).toContain("/admin-recovery?token=");
});

test("the last admin who can sign in can't delete their own account", async ({
  page,
  gamma,
  env,
}) => {
  await issueAdminRecoveryLink(page, gamma, "dschrute");
  await saveAdmins(page, gamma.url, [
    await userId(env, adminCredentials(gamma).cid),
    await userId(env, "dschrute"),
  ]);
  await expect(page).toHaveURL(/\/admins$/);
  expect(await isAdmin(env, "dschrute")).toBe(true);

  // Adding a passkey removed the admin's password, so no password is asked for.
  await page.goto(`${gamma.url}/delete-your-account`);
  await page.getByRole("button", { name: "Delete the account" }).click();
  await expect(page.getByText(refused)).toBeVisible();
  expect(await userId(env, adminCredentials(gamma).cid)).not.toBe("");

  await page.goto(`${gamma.url}/users`);
  await personWithText(page, adminCredentials(gamma).cid)
    .getByRole("link")
    .first()
    .click();
  await confirmAction(
    page,
    articleByHeading(page, "User details").getByRole("button", {
      name: "Delete user",
      exact: true,
    }),
    "Delete user",
  );
  await expect(page.getByText(refused)).toBeVisible();
  expect(await isAdmin(env, adminCredentials(gamma).cid)).toBe(true);
  expect(await usableAdmins(env)).toBe(1);

  // Nothing was revoked by the refused deletions.
  await page.goto(`${gamma.url}/users`);
  await expect(page.getByRole("link", { name: "Hey, admin!" })).toBeVisible();
});

test("an admin locking the other admin while being demoted by them leaves one admin who can sign in", async ({
  page,
  browser,
  gamma,
  env,
}) => {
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
    const me = await userId(env, adminCredentials(gamma).cid);
    const jimId = await userId(env, "jhalpert");
    await saveAdmins(page, gamma.url, [me, jimId]);
    await expect(page).toHaveURL(/\/admins$/);
    expect(await usableAdmins(env)).toBe(2);

    await jim.goto(gamma.url);
    await logout(jim);
    await signInWithPasskey(jim);
    await jim.goto(`${gamma.url}/admins`);
    const { users } = await rpcJson<{
      users: { id: string; checked?: boolean }[];
    }>(jim, gamma.url, "AdminService/ListAdmins");
    const { csrfToken: jimCsrf } = await rpcJson<{ csrfToken: string }>(
      jim,
      gamma.url,
      "SessionService/GetSession",
    );
    const demoteAdmin = [
      ...users.filter((u) => u.checked && u.id !== me).map((u) => u.id),
      jimId,
    ];

    const [locked, demoted] = await Promise.all([
      rpc(page, gamma.url, "PeopleService/SetUserLocked", {
        id: jimId,
        locked: true,
      }),
      rpc(
        jim,
        gamma.url,
        "AdminService/SetAdmins",
        { userIds: demoteAdmin },
        // Fetched beforehand, so that both changes start together.
        { csrf: false, headers: { "X-CSRF-TOKEN": jimCsrf } },
      ),
    ]);
    expect(locked.status()).toBeLessThan(500);
    expect(demoted.status()).toBeLessThan(500);

    expect(await usableAdmins(env)).toBe(1);
  } finally {
    await other.close();
  }
});
