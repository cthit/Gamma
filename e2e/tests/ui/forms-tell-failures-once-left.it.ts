import { signal } from "../../helpers/hold-calls";
import { confirmReset } from "../../helpers/credentials-dialog";
import type { Page, Route } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";

const onePixelPng = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

test("a form whose save fails on a field after the admin left it says why", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/types`);

  const answer = await answerLater(
    page,
    gamma.url,
    "SuperGroupTypesService/CreateSuperGroupType",
  );
  const type = page.getByLabel("Type", { exact: true });
  await type.fill("committee");
  await type.press("Enter");
  expect(await answer.read).toBe(false);

  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(type).toHaveCount(0);
  answer.release();

  await expect(
    page.getByRole("alert").filter({ hasText: "Type already exist" }),
  ).toBeVisible();
});

test("an upload of a group image that fails after the user left the page says why", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);

  const answer = await answerLater(
    page,
    gamma.url,
    "GroupsService/SetGroupImage",
  );
  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: Buffer.alloc(100),
  });
  await page
    .getByRole("button", { name: "Upload avatar", exact: true })
    .click();
  expect(await answer.read).toBe(false);

  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "Upload avatar", exact: true }),
  ).toHaveCount(0);
  answer.release();

  await expect(
    page.getByRole("alert").filter({ hasText: "Failed to upload avatar." }),
  ).toBeVisible();
});

test("a group image uploaded with a double click is uploaded once", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const uploads: string[] = [];
  page.on("request", (request) => {
    if (request.url().endsWith(".GroupsService/SetGroupImage")) {
      uploads.push(request.url());
    }
  });

  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: onePixelPng,
  });
  const upload = page.getByRole("button", {
    name: "Upload avatar",
    exact: true,
  });
  const [uploaded] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/SetGroupImage"),
    ),
    upload.evaluate((button: HTMLButtonElement) => {
      button.click();
      button.click();
    }),
  ]);
  expect(uploaded.ok()).toBe(true);
  await expect(upload).toBeDisabled();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 1000)),
  );
  expect(uploads).toHaveLength(1);
});

test("an account deletion that fails once the user has left it and opened it again says why, once", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/delete-your-account`);

  const { promise: later, resolve: release } = signal();
  const { promise: calledGamma, resolve: called } = signal();
  await page.route(
    "**/rpc/gamma.web.v1.AccountDeletionService/DeleteAccount",
    async (route) => {
      called();
      await later;
      await route
        .fulfill({
          status: 409,
          contentType: "application/json",
          body: JSON.stringify({
            code: "aborted",
            message: "Your account was changed meanwhile.",
          }),
        })
        .catch(() => undefined);
    },
    { times: 1 },
  );
  await page
    .getByLabel("Confirm password", { exact: true })
    .fill("password1337");
  await page.getByRole("button", { name: "Delete the account" }).click();
  await calledGamma;

  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "Delete the account" }),
  ).toHaveCount(0);
  await page.goBack();
  await expect(
    page.getByRole("button", { name: "Delete the account" }),
  ).toBeEnabled();
  release();

  const told = page
    .getByRole("alert")
    .filter({ hasText: "Your account was changed meanwhile." });
  await expect(told).toBeVisible();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 1000)),
  );
  await expect(told).toHaveCount(1);
  await expect(told.getByRole("button", { name: "Reload" })).toBeVisible();
});

test("a reset of how a user signs in that fails while the admin tries to leave the user says why, once", async ({
  page,
  env,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const tuna = await env.postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-tAc",
    "SELECT user_id FROM g_user WHERE cid = 'jhalpert'",
  ]);
  await page.goto(`${gamma.url}/users/${tuna.stdout.trim()}`);

  const { promise: later, resolve: release } = signal();
  const { promise: calledGamma, resolve: called } = signal();
  await page.route(
    "**/rpc/gamma.web.v1.PeopleService/ResetSignIn",
    async (route) => {
      called();
      await later;
      await route
        .fulfill({
          status: 400,
          contentType: "application/json",
          body: JSON.stringify({
            code: "failed_precondition",
            message: "The reset was turned down.",
          }),
        })
        .catch(() => undefined);
    },
    { times: 1 },
  );
  await confirmReset(page, "Reset sign-in");
  await calledGamma;

  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  await expect(articleByHeading(page, "How the user signs in")).toHaveCount(1);
  release();

  const told = page
    .getByRole("alert")
    .filter({ hasText: "The reset was turned down." });
  await expect(told).toBeVisible();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 1000)),
  );
  await expect(told).toHaveCount(1);
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(articleByHeading(page, "How the user signs in")).toHaveCount(0);
});

async function answerLater(
  page: Page,
  baseUrl: string,
  method: string,
): Promise<{ read: Promise<boolean>; release: () => void }> {
  const { promise: later, resolve: release } = signal();
  const { promise: answered, resolve: read } = Promise.withResolvers<boolean>();
  await page.route(
    `**/rpc/gamma.web.v1.${method}`,
    async (route: Route) => {
      const response = await route.fetch({
        headers: {
          ...route.request().headers(),
          Origin: new URL(baseUrl).origin,
          "Sec-Fetch-Site": "same-origin",
        },
      });
      read(response.ok());
      await later;
      await route.fulfill({ response }).catch(() => undefined);
    },
    { times: 1 },
  );
  return { read: answered, release };
}
