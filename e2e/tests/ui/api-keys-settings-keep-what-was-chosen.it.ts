import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

// An info api key's settings are saved from its page as a whole list, with the version of the
// settings the page started from: a list that someone else saved since is never saved over.

interface InfoSettings {
  version?: number;
  superGroupTypes?: string[];
}

/** A new info api key, and the super group types its settings can choose from. */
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
      keyType: "INFO",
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
): Promise<InfoSettings> {
  const { infoSettings } = await rpcJson<{ infoSettings: InfoSettings }>(
    page,
    baseUrl,
    "ApiKeysService/GetApiKey",
    { id },
  );
  return infoSettings;
}

/** Adds a type to the settings, and chooses `type` for it. */
async function addType(page: Page, type: string): Promise<void> {
  const card = articleByHeading(page, "Info settings");
  await card.getByRole("button", { name: "Add type", exact: true }).click();
  await card
    .getByRole("combobox", { name: "Super group type", exact: true })
    .last()
    .selectOption(type);
}

async function save(page: Page) {
  const [response] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".ApiKeysService/SetApiKeyInfoSettings"),
    ),
    articleByHeading(page, "Info settings")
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

  // The page loads what it shows again when the window gets the focus back a while later.
  await page.clock.install();
  await page.goto(`${gamma.url}/api-keys/${id}`);
  await addType(page, mine ?? "");

  // Someone else saves the settings meanwhile, and the page loads them.
  await rpcJson(page, gamma.url, "ApiKeysService/SetApiKeyInfoSettings", {
    id,
    version: 0,
    superGroupTypes: [theirs],
  });
  await page.clock.fastForward("02:00");
  await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".ApiKeysService/GetApiKey"),
    ),
    page.evaluate(() => window.dispatchEvent(new Event("visibilitychange"))),
  ]);

  // What the admin chose is still there.
  const chosen = articleByHeading(page, "Info settings").getByRole("combobox", {
    name: "Super group type",
    exact: true,
  });
  await expect(chosen).toHaveCount(1);
  await expect(chosen).toHaveValue(mine ?? "");

  // Saving it would undo their change, which the admin hasn't seen.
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
  await expect(articleByHeading(page, "Info settings")).toBeVisible();

  // From now on, loading the key fails.
  await page.route("**/rpc/gamma.web.v1.ApiKeysService/GetApiKey", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ code: "unavailable", message: "Unavailable" }),
    }),
  );

  await addType(page, first ?? "");
  expect((await save(page)).ok()).toBe(true);
  await expect(page.getByText("Info settings saved")).toBeVisible();

  await addType(page, second ?? "");
  expect((await save(page)).ok()).toBe(true);
  // Gamma keeps them in an order of its own.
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
  const chosen = articleByHeading(page, "Info settings").getByRole("combobox", {
    name: "Super group type",
    exact: true,
  });
  await expect(chosen).toHaveCount(0);
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(page).toHaveURL(`${gamma.url}/`);

  // Someone else saves the settings meanwhile. The admin opens the key's page again a while
  // later, from what was loaded of it then, and the page loads it again.
  await rpcJson(page, gamma.url, "ApiKeysService/SetApiKeyInfoSettings", {
    id,
    version: 0,
    superGroupTypes: [theirs],
  });
  await page.clock.fastForward("02:00");
  await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".ApiKeysService/GetApiKey"),
    ),
    page.goBack(),
  ]);

  // The card shows their change, and a change from it is saved.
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

  // Gamma's answer takes until the card has been looked at.
  let release = () => {
    // Replaced below.
  };
  const later = new Promise<void>((resolve) => {
    release = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/SetApiKeyInfoSettings",
    async (route) => {
      await later;
      await route.continue().catch(() => undefined);
    },
    { times: 1 },
  );
  const card = articleByHeading(page, "Info settings");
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

  // A change made now would be dropped once the save is done.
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
  await expect(page.getByText("Info settings saved")).toBeVisible();
  for (const control of [
    type,
    // The type is saved now.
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

  // Gamma saves the admin's settings, but its answer arrives late.
  let release = () => {
    // Replaced below.
  };
  const later = new Promise<void>((resolve) => {
    release = resolve;
  });
  let gammaSaved: (ok: boolean) => void = () => {
    // Replaced below.
  };
  const savedByGamma = new Promise<boolean>((resolve) => {
    gammaSaved = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/SetApiKeyInfoSettings",
    async (route) => {
      // Made from here rather than the browser, so it says it comes from Gamma's own pages as
      // the browser would.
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

  // Someone else saves the settings after that, and the page loads them.
  await rpcJson(page, gamma.url, "ApiKeysService/SetApiKeyInfoSettings", {
    id,
    version: 1,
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

  // From now on, loading the key fails: the page shows what it holds.
  await page.route("**/rpc/gamma.web.v1.ApiKeysService/GetApiKey", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ code: "unavailable", message: "Unavailable" }),
    }),
  );
  release();
  expect((await answered).ok()).toBe(true);
  await expect(page.getByText("Info settings saved")).toBeVisible();

  // The card shows their newer settings, not the admin's older ones, and a change from them is
  // saved.
  const chosen = articleByHeading(page, "Info settings").getByRole("combobox", {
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
