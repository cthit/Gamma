import { confirmReset } from "../../helpers/credentials-dialog";
import type { Dialog, Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { signal, holdCalls } from "../../helpers/hold-calls";
import { redirectAnswer, rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

async function settle(page: Page): Promise<void> {
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
}

test("a save answered with a sign-in step after the admin went elsewhere leaves them there", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/users`);
  await personWithText(page, "jhalpert").getByRole("link").first().click();
  await expect(
    page.getByRole("heading", { level: 2, name: "Big Tuna", exact: true }),
  ).toBeVisible();
  const userPage = new URL(page.url()).pathname;
  await page.goto(`${gamma.url}${userPage}/edit`);
  await expect(page.getByLabel("Nick", { exact: true })).toBeVisible();

  const { promise: released, resolve: release } = signal();
  const madeFrom: string[] = [];
  await page.route(
    "**/rpc/gamma.web.v1.PeopleService/UpdateUser",
    async (route) => {
      madeFrom.push(route.request().headers()["x-gamma-page"] ?? "");
      await released;
      await route.fulfill({
        status: 401,
        contentType: "application/json",
        body: redirectAnswer("/login/confirm"),
      });
    },
  );
  await page.getByRole("button", { name: "Save" }).click();
  await page.getByRole("link", { name: "People", exact: true }).first().click();
  await page.waitForURL((url) => url.pathname === "/users");
  await expect(
    page.getByRole("heading", { level: 2, name: "People", exact: true }),
  ).toBeVisible();

  const answered = page.waitForResponse((response) =>
    response.url().endsWith("/rpc/gamma.web.v1.PeopleService/UpdateUser"),
  );
  release();
  await answered;
  await settle(page);
  expect(new URL(page.url()).pathname).toBe("/users");
  await expect(
    page.getByRole("heading", { level: 2, name: "People", exact: true }),
  ).toBeVisible();
  await expect(page.getByRole("alert")).toHaveCount(0);
  expect(madeFrom).toEqual([`${userPage}/edit`]);
});

test("a reset of a token stays kept when another call on its page is answered with a sign-in step", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const { credentials } = await rpcJson<{ credentials: { apiKeyId: string } }>(
    page,
    gamma.url,
    "ApiKeysService/CreateApiKey",
    {
      prettyName: uniqueLabel("E2E key").slice(0, 25),
      svDescription: "E2E",
      enDescription: "E2E",
      keyType: "INFO",
    },
  );
  const path = `/api-keys/${credentials.apiKeyId}`;
  await page.goto(`${gamma.url}${path}`);
  await expect(
    articleByHeading(page, "Directory super-group types"),
  ).toBeVisible();

  const dialogs: string[] = [];
  page.on("dialog", (dialog: Dialog) => {
    dialogs.push(dialog.type());
    void (dialog.type() === "confirm" ? dialog.accept() : dialog.dismiss());
  });

  const releaseReset = await holdCalls(page, "ApiKeysService/ResetApiKeyToken");
  await confirmReset(page, "Reset token");
  await expect(
    page.getByRole("button", { name: "Reset token", exact: true }),
  ).toBeDisabled();

  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/SetApiKeyDirectorySettings",
    (route) =>
      route.fulfill({
        status: 401,
        contentType: "application/json",
        body: redirectAnswer("/login/confirm"),
      }),
    { times: 1 },
  );
  const settings = articleByHeading(page, "Directory super-group types");
  await settings.getByRole("button", { name: "Add type", exact: true }).click();
  await settings.getByRole("button", { name: "Save", exact: true }).click();
  await expect.poll(() => dialogs).toEqual(["beforeunload"]);
  await settle(page);
  expect(new URL(page.url()).pathname).toBe(path);

  await page.getByRole("link", { name: "Home", exact: true }).click();
  await settle(page);
  expect(new URL(page.url()).pathname).toBe(path);

  releaseReset();
  await expect(
    articleByHeading(page, "Credentials").getByRole("button", {
      name: "Show API key",
      exact: true,
    }),
  ).toBeVisible();
  expect(new URL(page.url()).pathname).toBe(path);
});
