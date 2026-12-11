import type { Locator, Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { rowWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { callHeaders, csrfToken, rpcJson } from "../../helpers/rpc";
import type { GammaEnvironment } from "../../gamma-setup";

// The admins and GDPR pages save the whole list of who is checked. They open with the list as it is
// when they are opened, and a list that someone else has changed since the page loaded it must not
// be saved over their change.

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

const isGdprTrained = async (env: GammaEnvironment, cid: string) =>
  (await sql(
    env,
    `SELECT count(*) FROM g_gdpr_trained t JOIN g_user u USING (user_id) WHERE u.cid='${cid}'`,
  )) === "1";

interface Checklist {
  users: { id: string; checked?: boolean }[];
}

/** Another admin changes a list, as the admin of `page` but from somewhere else. */
async function changeElsewhere(
  page: Page,
  baseUrl: string,
  service: "AdminService/" | "GdprTrainingService/",
  change: (checked: string[]) => string[],
): Promise<void> {
  const [list, set] =
    service === "AdminService/"
      ? ["ListAdmins", "SetAdmins"]
      : ["ListGdprTrained", "SetGdprTrained"];
  const { users } = await rpcJson<Checklist>(page, baseUrl, service + list);
  const loadedUserIds = users
    .filter((user) => user.checked)
    .map((user) => user.id);
  await rpcJson(page, baseUrl, service + set, {
    userIds: change(loadedUserIds),
    loadedUserIds,
  });
}

/** The answer to a call of the list, as Gamma gives it now, in the binary form that pages get. */
async function answerNow(
  page: Page,
  baseUrl: string,
  method: string,
): Promise<Buffer> {
  const response = await page.request.post(
    `${baseUrl}/rpc/gamma.web.v1.${method}`,
    {
      headers: {
        ...callHeaders(baseUrl),
        "Content-Type": "application/proto",
        "X-CSRF-TOKEN": await csrfToken(page.request, baseUrl),
      },
      data: Buffer.alloc(0),
    },
  );
  expect(response.ok()).toBe(true);
  return response.body();
}

/**
 * Points at the link of a page, then opens it, while any preload of the list is slow: a call of
 * `method` that a preload makes is answered with `stale`, an answer from before a change, and only
 * once the page has been opened. A page that showed a preload's list would show the stale one.
 */
async function openWhilePreloadIsSlow(
  page: Page,
  link: Locator,
  method: string,
  stale: Buffer,
  chunk: RegExp,
): Promise<void> {
  let release = () => {
    // Replaced below.
  };
  const opened = new Promise<void>((resolve) => {
    release = resolve;
  });
  const isList = (url: URL) => url.pathname.endsWith(`.${method}`);
  const answers: Promise<void>[] = [];
  await page.route(isList, (route) => {
    const answer = (async () => {
      // A preload's calls tell Gamma no page.
      if (route.request().headers()["x-gamma-page"] !== undefined) {
        await route.continue();
        return;
      }
      await opened;
      await route.fulfill({ contentType: "application/proto", body: stale });
    })();
    answers.push(answer);
    return answer;
  });
  // Pointing at the link loads the page's code, and would load its list in advance with it.
  await Promise.all([
    page.waitForResponse((response) =>
      chunk.test(new URL(response.url()).pathname),
    ),
    link.hover(),
  ]);
  await link.click();
  release();
  await Promise.all(answers);
  await page.unroute(isList);
}

/** Checks `id` if it isn't checked, or unchecks it if it is. */
function toggle(id: string): (checked: string[]) => string[] {
  return (checked) =>
    checked.includes(id)
      ? checked.filter((other) => other !== id)
      : [...checked, id];
}

function checkbox(page: Page, nick: string) {
  return rowWithText(page, nick).getByRole("checkbox");
}

test("the admins page opens with who is an admin now, and refuses to save over a change made meanwhile", async ({
  page,
  gamma,
  env,
}) => {
  const tuna = await userId(env, "jhalpert");
  const pam = await userId(env, "pbeesly");
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );

  // Big Tuna is an admin when the pointer rests on the link, which could load the list in advance.
  await changeElsewhere(page, gamma.url, "AdminService/", (ids) => [
    ...ids,
    tuna,
  ]);
  const stale = await answerNow(page, gamma.url, "AdminService/ListAdmins");
  // Then someone else takes it back, before that list would be there and the page is opened.
  await changeElsewhere(page, gamma.url, "AdminService/", (ids) =>
    ids.filter((id) => id !== tuna),
  );
  await openWhilePreloadIsSlow(
    page,
    page.getByRole("link", { name: "Admins", exact: true }),
    "AdminService/ListAdmins",
    stale,
    /^\/assets\/admins-[\w-]+\.js$/,
  );
  await expect(page.getByRole("table", { name: "Admins" })).toBeVisible();
  await expect(checkbox(page, "Big Tuna")).not.toBeChecked();

  // While the page is open, someone else makes Pam-Pam an admin.
  await changeElsewhere(page, gamma.url, "AdminService/", (ids) => [
    ...ids,
    pam,
  ]);
  await checkbox(page, "Big Tuna").check();
  const [refused] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".AdminService/SetAdmins"),
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);
  expect(refused.status()).toBe(409);
  const alert = page
    .getByRole("alert")
    .filter({ hasText: "Someone else changed who is an admin" });
  await expect(alert).toBeVisible();
  // Nothing was saved: Pam-Pam stays an admin, and Big Tuna doesn't become one.
  expect(await isAdmin(env, "pbeesly")).toBe(true);
  expect(await isAdmin(env, "jhalpert")).toBe(false);

  // Reloading shows the change, and saving from there works.
  await alert.getByRole("button", { name: "Reload" }).click();
  await expect(checkbox(page, "Pam-Pam")).toBeChecked();
  await checkbox(page, "Big Tuna").check();
  const [saved] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".AdminService/SetAdmins"),
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);
  expect(saved.ok()).toBe(true);
  await expect(page.getByText("Saved who is an admin.")).toBeVisible();
  expect(await isAdmin(env, "pbeesly")).toBe(true);
  expect(await isAdmin(env, "jhalpert")).toBe(true);
});

test("the GDPR page refuses to save over a change made meanwhile", async ({
  page,
  gamma,
  env,
}) => {
  const pam = await userId(env, "pbeesly");
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );
  await page.getByRole("link", { name: "Gdpr trained", exact: true }).click();
  await expect(page.getByRole("table", { name: "Gdpr trained" })).toBeVisible();
  const tunaWasTrained = await checkbox(page, "Big Tuna").isChecked();

  await changeElsewhere(page, gamma.url, "GdprTrainingService/", (ids) =>
    ids.includes(pam) ? ids.filter((id) => id !== pam) : [...ids, pam],
  );
  const pamIsTrained = await isGdprTrained(env, "pbeesly");

  await checkbox(page, "Big Tuna").setChecked(!tunaWasTrained);
  const [refused] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GdprTrainingService/SetGdprTrained"),
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);
  expect(refused.status()).toBe(409);
  await expect(
    page
      .getByRole("alert")
      .filter({ hasText: "Someone else changed who is GDPR trained" }),
  ).toBeVisible();
  expect(await isGdprTrained(env, "pbeesly")).toBe(pamIsTrained);
  expect(await isGdprTrained(env, "jhalpert")).toBe(tunaWasTrained);
});

test("the GDPR page opens with who is GDPR trained now", async ({
  page,
  gamma,
  env,
}) => {
  const tuna = await userId(env, "jhalpert");
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );

  const toggleTuna = toggle(tuna);
  await changeElsewhere(page, gamma.url, "GdprTrainingService/", toggleTuna);
  const stale = await answerNow(
    page,
    gamma.url,
    "GdprTrainingService/ListGdprTrained",
  );
  await changeElsewhere(page, gamma.url, "GdprTrainingService/", toggleTuna);
  const tunaIsTrained = await isGdprTrained(env, "jhalpert");

  await openWhilePreloadIsSlow(
    page,
    page.getByRole("link", { name: "Gdpr trained", exact: true }),
    "GdprTrainingService/ListGdprTrained",
    stale,
    /^\/assets\/gdpr-[\w-]+\.js$/,
  );
  await expect(page.getByRole("table", { name: "Gdpr trained" })).toBeVisible();
  await expect(checkbox(page, "Big Tuna")).toBeChecked({
    checked: tunaIsTrained,
  });
});

test("the message that a list was changed meanwhile can be dismissed, and goes when another page opens", async ({
  page,
  gamma,
  env,
}) => {
  const pam = await userId(env, "pbeesly");
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );
  await page.getByRole("link", { name: "Gdpr trained", exact: true }).click();
  await expect(page.getByRole("table", { name: "Gdpr trained" })).toBeVisible();
  await changeElsewhere(page, gamma.url, "GdprTrainingService/", toggle(pam));
  await checkbox(page, "Big Tuna").click();
  const alert = page
    .getByRole("alert")
    .filter({ hasText: "Someone else changed who is GDPR trained" });
  const save = page.getByRole("button", { name: "Save" });

  await save.click();
  await expect(alert.getByRole("button", { name: "Reload" })).toBeVisible();
  await alert.getByRole("button", { name: "Dismiss" }).click();
  await expect(alert).toBeHidden();

  await save.click();
  await expect(alert).toBeVisible();
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(page).toHaveURL((url) => url.pathname === "/");
  await expect(alert).toBeHidden();
});

test("a save refused after another page opened says so, but offers to reload neither page", async ({
  page,
  gamma,
  env,
}) => {
  const pam = await userId(env, "pbeesly");
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );
  await page.getByRole("link", { name: "Gdpr trained", exact: true }).click();
  await expect(page.getByRole("table", { name: "Gdpr trained" })).toBeVisible();
  await changeElsewhere(page, gamma.url, "GdprTrainingService/", toggle(pam));
  await checkbox(page, "Big Tuna").click();

  // The save is answered only once the admin has gone home.
  let release = () => {
    // Replaced below.
  };
  const home = new Promise<void>((resolve) => {
    release = resolve;
  });
  const isSave = (url: URL) =>
    url.pathname.endsWith(".GdprTrainingService/SetGdprTrained");
  await page.route(isSave, async (route) => {
    await home;
    await route.continue();
  });
  const refused = page.waitForResponse((response) =>
    isSave(new URL(response.url())),
  );
  await page.getByRole("button", { name: "Save" }).click();
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(page).toHaveURL((url) => url.pathname === "/");
  release();

  const response = await refused;
  expect(response.status()).toBe(409);
  // The admin learns that the save failed, but neither the page it was made from, which is gone,
  // nor home is offered to reload.
  await expect(
    page
      .getByRole("alert")
      .filter({ hasText: "Someone else changed who is GDPR trained" }),
  ).toBeVisible();
  await expect(page.getByRole("button", { name: "Reload" })).toHaveCount(0);
});
