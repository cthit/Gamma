import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { leaveDocument } from "../../helpers/document-left";
import { heldQueryClient, holdQueryClient } from "../../helpers/query-cache";
import { redirectAnswer } from "../../helpers/rpc";
import { currentTimeStep, totpCode } from "../../helpers/totp";

async function showFromCache(page: Page): Promise<void> {
  const loaded = page.waitForEvent("framenavigated", {
    predicate: (frame) => frame === page.mainFrame(),
    timeout: 15000,
  });
  await page.evaluate(() => {
    const browser = globalThis as unknown as {
      dispatchEvent: (event: unknown) => boolean;
      PageTransitionEvent: new (
        type: string,
        init: { persisted: boolean },
      ) => unknown;
    };
    browser.dispatchEvent(
      new browser.PageTransitionEvent("pageshow", { persisted: true }),
    );
  });
  await loaded;
  await page.waitForLoadState();
  expect(
    await page.evaluate(
      () =>
        (
          globalThis as unknown as {
            performance: {
              getEntriesByType: (type: string) => { type: string }[];
            };
          }
        ).performance.getEntriesByType("navigation")[0]?.type,
    ),
  ).toBe("reload");
}

async function pageAfterLeaving(page: Page) {
  return page.evaluate(() => {
    interface Element {
      tagName: string;
      childNodes: ArrayLike<unknown>;
    }
    const body = (
      globalThis as unknown as {
        document: { body: { innerHTML: string; children: ArrayLike<Element> } };
      }
    ).document.body;
    return {
      html: body.innerHTML,
      rootEmpty: Array.from(body.children).every(
        (element) =>
          element.tagName === "SCRIPT" || element.childNodes.length === 0,
      ),
    };
  });
}

function shows(html: string, secret: string): boolean {
  return html.replace(/<[^>]*>|\s/g, "").includes(secret);
}

test("the key of an authenticator app and a new recovery key are gone from the page and from memory as the document is left", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await page.goto(`${gamma.url}/me/security`);
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();
  const readKey = async () =>
    (
      await page
        .getByLabel("Key to enter in the app", { exact: true })
        .innerText()
    ).replace(/\s/g, "");
  const secret = await readKey();
  await holdQueryClient(page);
  expect(
    (await heldQueryClient(page)).strings.map((string) =>
      string.replace(/\s/g, ""),
    ),
  ).toContain(secret);

  await leaveDocument(page);
  const left = await pageAfterLeaving(page);
  expect(left.rootEmpty).toBe(true);
  expect(shows(left.html, secret)).toBe(false);
  const cache = await heldQueryClient(page);
  expect(cache).toEqual({ queries: 0, mutations: 0, strings: [] });

  await showFromCache(page);
  const again = await readKey();
  await page
    .getByLabel("Code from the app", { exact: true })
    .fill(totpCode(again, currentTimeStep()));
  await page.getByRole("button", { name: "Turn on" }).click();
  await expect(
    page.getByRole("heading", { name: "Save your recovery key" }),
  ).toBeVisible();
  const recoveryKey = (
    await page.getByLabel("Your recovery key", { exact: true }).innerText()
  ).replace(/\s/g, "");
  expect(recoveryKey).toHaveLength(64);
  await holdQueryClient(page);
  expect(
    (await heldQueryClient(page)).strings.map((string) =>
      string.replace(/\s/g, ""),
    ),
  ).toContain(recoveryKey);

  await leaveDocument(page);
  const leftKey = await pageAfterLeaving(page);
  expect(leftKey.rootEmpty).toBe(true);
  expect(shows(leftKey.html, recoveryKey)).toBe(false);
  expect(await heldQueryClient(page)).toEqual({
    queries: 0,
    mutations: 0,
    strings: [],
  });
  await showFromCache(page);
});

async function saveSentToAStepThatNeverOpens(page: Page, url: string) {
  await page.route(
    "**/rpc/gamma.web.v1.MeService/UpdateMe",
    (route) =>
      route.fulfill({
        status: 401,
        contentType: "application/json",
        body: redirectAnswer("/login/confirm"),
      }),
    { times: 1 },
  );
  await page.route(
    `${url}/login/confirm`,
    (route) => route.fulfill({ status: 204 }),
    { times: 1 },
  );
  await page.getByRole("button", { name: "Edit" }).click();
  await expect(page.getByText("Editing your information")).toBeVisible();
  const stepLoaded = page.waitForRequest(`${url}/login/confirm`);
  await page.getByRole("button", { name: "Save" }).click();
  await stepLoaded;
  await expect(page.getByRole("button", { name: "Save" })).toBeDisabled();
}

test("a document that a sign-in step left is loaded again when it is shown from the cache, and isn't busy", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await saveSentToAStepThatNeverOpens(page, gamma.url);

  await leaveDocument(page);
  expect((await pageAfterLeaving(page)).rootEmpty).toBe(true);
  await showFromCache(page);
  await expect(page.getByRole("button", { name: "Edit" })).toBeEnabled();
  await page.getByRole("button", { name: "Edit" }).click();
  await expect(page.getByRole("button", { name: "Save" })).toBeEnabled();
});

test("a save whose sign-in step never opens is done once the document stays, without a message", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await saveSentToAStepThatNeverOpens(page, gamma.url);

  await expect(page.getByRole("button", { name: "Save" })).toBeEnabled({
    timeout: 20000,
  });
  await expect(page.getByRole("alert")).toHaveCount(0);
  expect(new URL(page.url()).pathname).toBe("/");
});

test("a new password whose next page never opens stays saved, and the user is told to reload", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await page.getByRole("button", { name: "Change password" }).click();
  await page
    .getByLabel("Current password", { exact: true })
    .fill("password1337");
  await page
    .getByLabel("New password", { exact: true })
    .fill("a new password 1337");
  await page
    .getByLabel("Confirm new password", { exact: true })
    .fill("a new password 1337");
  await page.route(
    `${gamma.url}/login?security-changed`,
    (route) => route.fulfill({ status: 204 }),
    { times: 1 },
  );
  const stepLoaded = page.waitForRequest(`${gamma.url}/login?security-changed`);
  await page.getByRole("button", { name: "Save new password" }).click();
  await stepLoaded;

  await expect(
    page
      .getByRole("alert")
      .filter({ hasText: "The page did not open. Reload the page." }),
  ).toBeVisible({ timeout: 20000 });
  await expect(page.getByText("That didn't work")).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "Save new password" }),
  ).toBeDisabled();
  await page.getByRole("button", { name: "Reload", exact: true }).click();
  await page.waitForURL((url) => url.pathname === "/login");
});
