import { signal } from "../../helpers/hold-calls";
import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

interface DirectorySettings {
  version?: number;
  restrictSuperGroupTypes?: boolean;
  superGroupTypes?: string[];
}

const HEADING = "Directory super-group types";
const SAVED_TOAST = "Directory settings saved";

async function infoKey(
  page: Page,
  baseUrl: string,
): Promise<{ id: string; types: string[] }> {
  const { credentials } = await rpcJson<{ credentials: { apiKeyId: string } }>(
    page,
    baseUrl,
    "ApiKeysService/CreateApiKey",
    {
      prettyName: uniqueLabel("E2E key").slice(0, 25),
      svDescription: "E2E",
      enDescription: "E2E",
      scopes: [
        "profiles:read",
        "super-groups:read",
        "groups:read",
        "memberships:read",
      ],
      restrictSuperGroupTypes: true,
    },
  );
  const id = credentials.apiKeyId;
  const { superGroupTypes } = await rpcJson<{ superGroupTypes: string[] }>(
    page,
    baseUrl,
    "ApiKeysService/GetApiKey",
    { id },
  );
  expect(superGroupTypes.length).toBeGreaterThanOrEqual(2);
  return { id, types: superGroupTypes };
}

async function savedSettings(
  page: Page,
  baseUrl: string,
  id: string,
): Promise<DirectorySettings> {
  const { directorySettings } = await rpcJson<{
    directorySettings: DirectorySettings;
  }>(page, baseUrl, "ApiKeysService/GetApiKey", { id });
  return directorySettings;
}

async function addType(page: Page, type: string): Promise<void> {
  const card = articleByHeading(page, HEADING);
  await card.getByRole("button", { name: "Add type", exact: true }).click();
  await card
    .getByRole("combobox", { name: "Super group type", exact: true })
    .last()
    .selectOption(type);
}

async function save(page: Page) {
  const [response] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".ApiKeysService/SetApiKeyDirectorySettings"),
    ),
    articleByHeading(page, HEADING)
      .getByRole("button", { name: "Save", exact: true })
      .click(),
  ]);
  return response;
}

test("an info key's settings keep what the admin chose when the page loads the key again, and don't save over someone else's change", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const { id, types } = await infoKey(page, gamma.url);
  const [theirs, mine] = types;

  await page.clock.install();
  await page.goto(`${gamma.url}/api-keys/${id}`);
  await addType(page, mine ?? "");

  await rpcJson(page, gamma.url, "ApiKeysService/SetApiKeyDirectorySettings", {
    id,
    version: 0,
    restrictSuperGroupTypes: true,
    superGroupTypes: [theirs],
  });
  await page.clock.fastForward("02:00");
  await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".ApiKeysService/GetApiKey"),
    ),
    page.evaluate(() => window.dispatchEvent(new Event("visibilitychange"))),
  ]);

  const chosen = articleByHeading(page, HEADING).getByRole("combobox", {
    name: "Super group type",
    exact: true,
  });
  await expect(chosen).toHaveCount(1);
  await expect(chosen).toHaveValue(mine ?? "");

  expect((await save(page)).status()).toBe(409);
  const alert = page
    .getByRole("alert")
    .filter({ hasText: "modified by someone else" });
  await expect(alert.getByRole("button", { name: "Reload" })).toBeVisible();
  expect((await savedSettings(page, gamma.url, id)).superGroupTypes).toEqual([
    theirs,
  ]);
});

test("after saving an info key's settings, the next save is a change from them, also when loading the key again fails", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const { id, types } = await infoKey(page, gamma.url);
  const [first, second] = types;
  await page.goto(`${gamma.url}/api-keys/${id}`);
  await expect(articleByHeading(page, HEADING)).toBeVisible();

  await page.route("**/rpc/gamma.web.v1.ApiKeysService/GetApiKey", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ code: "unavailable", message: "Unavailable" }),
    }),
  );

  await addType(page, first ?? "");
  expect((await save(page)).ok()).toBe(true);
  await expect(page.getByText(SAVED_TOAST)).toBeVisible();

  await addType(page, second ?? "");
  expect((await save(page)).ok()).toBe(true);
  const saved = (await savedSettings(page, gamma.url, id)).superGroupTypes;
  expect([...(saved ?? [])].sort()).toEqual([first, second].sort());
});

test("an info key's settings that the admin hasn't changed follow the settings as loaded, also when the page opens from settings loaded a while ago", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const { id, types } = await infoKey(page, gamma.url);
  const [theirs, mine] = types;

  await page.clock.install();
  await page.goto(`${gamma.url}/api-keys/${id}`);
  const settings = articleByHeading(page, HEADING);
  const chosen = settings.getByRole("combobox", {
    name: "Super group type",
    exact: true,
  });
  await expect(settings).toBeVisible();
  await expect(chosen).toHaveCount(0);
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(page).toHaveURL(`${gamma.url}/`);
  await expect(settings).toBeHidden();

  await rpcJson(page, gamma.url, "ApiKeysService/SetApiKeyDirectorySettings", {
    id,
    version: 0,
    restrictSuperGroupTypes: true,
    superGroupTypes: [theirs],
  });
  await page.clock.fastForward("02:00");
  await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".ApiKeysService/GetApiKey"),
    ),
    page.goBack(),
  ]);

  await expect(chosen).toHaveCount(1);
  await expect(chosen).toHaveValue(theirs ?? "");
  await addType(page, mine ?? "");
  expect((await save(page)).ok()).toBe(true);
  const saved = (await savedSettings(page, gamma.url, id)).superGroupTypes;
  expect([...(saved ?? [])].sort()).toEqual([theirs, mine].sort());
});

test("an info key's settings can't be changed while they are saved", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const { id, types } = await infoKey(page, gamma.url);
  await page.goto(`${gamma.url}/api-keys/${id}`);
  await addType(page, types[0] ?? "");

  const { promise: later, resolve: release } = signal();
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/SetApiKeyDirectorySettings",
    async (route) => {
      await later;
      await route.continue().catch(() => undefined);
    },
    { times: 1 },
  );
  const card = articleByHeading(page, HEADING);
  const type = card.getByRole("combobox", {
    name: "Super group type",
    exact: true,
  });
  const addTypeButton = card.getByRole("button", {
    name: "Add type",
    exact: true,
  });
  const saveButton = card.getByRole("button", { name: "Save", exact: true });
  const answered = save(page);

  for (const control of [
    type,
    card.getByRole("button", { name: "Remove new type", exact: true }),
    addTypeButton,
    saveButton,
  ]) {
    await expect(control).toBeDisabled();
  }
  release();
  expect((await answered).ok()).toBe(true);
  await expect(page.getByText(SAVED_TOAST)).toBeVisible();
  for (const control of [
    type,
    card.getByRole("button", { name: `Remove ${types[0] ?? ""}`, exact: true }),
    addTypeButton,
    saveButton,
  ]) {
    await expect(control).toBeEnabled();
  }
});

test("a late answer to a save of an info key's settings doesn't show them over newer settings the page loaded meanwhile", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const { id, types } = await infoKey(page, gamma.url);
  const [mine, theirs] = types;

  await page.clock.install();
  await page.goto(`${gamma.url}/api-keys/${id}`);
  await addType(page, mine ?? "");

  const { promise: later, resolve: release } = signal();
  const { promise: savedByGamma, resolve: gammaSaved } =
    Promise.withResolvers<boolean>();
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/SetApiKeyDirectorySettings",
    async (route) => {
      const response = await route.fetch({
        headers: {
          ...route.request().headers(),
          Origin: new URL(gamma.url).origin,
          "Sec-Fetch-Site": "same-origin",
        },
      });
      gammaSaved(response.ok());
      await later;
      await route.fulfill({ response }).catch(() => undefined);
    },
    { times: 1 },
  );
  const answered = save(page);
  expect(await savedByGamma).toBe(true);

  await rpcJson(page, gamma.url, "ApiKeysService/SetApiKeyDirectorySettings", {
    id,
    version: 1,
    restrictSuperGroupTypes: true,
    superGroupTypes: [theirs],
  });
  await page.clock.fastForward("02:00");
  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.url().endsWith(".ApiKeysService/GetApiKey") && response.ok(),
    ),
    page.evaluate(() => window.dispatchEvent(new Event("visibilitychange"))),
  ]);

  await page.route("**/rpc/gamma.web.v1.ApiKeysService/GetApiKey", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ code: "unavailable", message: "Unavailable" }),
    }),
  );
  release();
  expect((await answered).ok()).toBe(true);
  await expect(page.getByText(SAVED_TOAST)).toBeVisible();

  const chosen = articleByHeading(page, HEADING).getByRole("combobox", {
    name: "Super group type",
    exact: true,
  });
  await expect(chosen).toHaveCount(1);
  await expect(chosen).toHaveValue(theirs ?? "");
  await addType(page, mine ?? "");
  expect((await save(page)).ok()).toBe(true);
  const saved = (await savedSettings(page, gamma.url, id)).superGroupTypes;
  expect([...(saved ?? [])].sort()).toEqual([theirs, mine].sort());
});
