import { confirmReset } from "../../helpers/credentials-dialog";
import type { Dialog, Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { holdCalls } from "../../helpers/hold-calls";
import { redirectAnswer, rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

// Gamma answers a call that needs a sign-in step, such as confirming an old sign-in, with the page
// of the step, before it does anything. The page goes there only while the user is still where the
// call was made: a user who went elsewhere meanwhile stays there. And it is only the call's own
// page that stops keeping the user: a call whose answer is shown once, still under way, keeps them.

/** Lets the page run for a while, for anything it would do by then to show. */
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

  // The admin's sign-in runs out as they save: Gamma answers with the step that confirms it, but
  // only once they have gone to People.
  let release = () => {
    // Replaced below.
  };
  const released = new Promise<void>((resolve) => {
    release = resolve;
  });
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
  // Nothing is told: the admin moved on.
  await expect(page.getByRole("alert")).toHaveCount(0);
  // Gamma was told the page the call was made from, to return to after the step.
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
  await expect(articleByHeading(page, "Info settings")).toBeVisible();

  const dialogs: string[] = [];
  page.on("dialog", (dialog: Dialog) => {
    dialogs.push(dialog.type());
    // Confirms are accepted; asked whether to leave, the admin stays.
    void (dialog.type() === "confirm" ? dialog.accept() : dialog.dismiss());
  });

  // The token is reset, and the answer is still on its way.
  const releaseReset = await holdCalls(page, "ApiKeysService/ResetApiKeyToken");
  await confirmReset(page, "Reset token");
  await expect(
    page.getByRole("button", { name: "Reset token", exact: true }),
  ).toBeDisabled();

  // Meanwhile, saving the settings is answered with a sign-in step: leaving for it would lose the
  // new token, so the page asks, and the admin stays.
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/SetApiKeyInfoSettings",
    (route) =>
      route.fulfill({
        status: 401,
        contentType: "application/json",
        body: redirectAnswer("/login/confirm"),
      }),
    { times: 1 },
  );
  const settings = articleByHeading(page, "Info settings");
  await settings.getByRole("button", { name: "Add type", exact: true }).click();
  await settings.getByRole("button", { name: "Save", exact: true }).click();
  await expect.poll(() => dialogs).toEqual(["beforeunload"]);
  await settle(page);
  expect(new URL(page.url()).pathname).toBe(path);

  // The page still keeps the admin: a link does nothing.
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await settle(page);
  expect(new URL(page.url()).pathname).toBe(path);

  // And the new token is shown, once, on the page.
  releaseReset();
  await expect(
    articleByHeading(page, "Credentials").getByRole("code").first(),
  ).toBeVisible();
  expect(new URL(page.url()).pathname).toBe(path);
});
