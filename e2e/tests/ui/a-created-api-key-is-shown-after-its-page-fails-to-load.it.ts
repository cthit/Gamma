import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { readApiKeyCredentials } from "../../helpers/api-keys";
import { adminCredentials } from "../../helpers/gamma";
import { uniqueLabel } from "../../helpers/strings";

// A new api key's token is shown once, on the page of the key that creating it opens. Should that
// page fail to load, such as when Gamma can't be reached for a moment, the key exists all the same:
// its token is kept while the user stays, and the error offers to load the page again to show it.

test("a new api key's token is shown once its page loads after failing", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/api-keys/create`);
  await page
    .getByLabel("Pretty name", { exact: true })
    .fill(uniqueLabel("E2E key").slice(0, 25));
  await page.getByLabel("Swedish description", { exact: true }).fill("E2E");
  await page.getByLabel("English description", { exact: true }).fill("E2E");

  // The key's page fails to load once, right after the key is created.
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/GetApiKey",
    (route) =>
      route.fulfill({
        status: 503,
        contentType: "application/json",
        body: JSON.stringify({
          code: "unavailable",
          message: "Gamma is not available right now",
        }),
      }),
    { times: 1 },
  );
  await page.getByRole("button", { name: "Create api key" }).click();
  await expect(
    page.getByRole("heading", { name: "This page could not be loaded" }),
  ).toBeVisible();
  await expect(page).toHaveURL(/\/api-keys\/[0-9a-f-]+$/);
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);

  await page.getByRole("button", { name: "Try again", exact: true }).click();
  await expect(page.getByText("Api key details")).toBeVisible();
  const { apiKeyToken, apiKeyId } = await readApiKeyCredentials(page);
  expect(apiKeyToken).not.toBe("");
  expect(page.url()).toContain(apiKeyId);

  // Shown once: not once the page is left and opened again.
  await page
    .getByRole("link", { name: "Api keys", exact: true })
    .first()
    .click();
  await page.waitForURL((url) => url.pathname === "/api-keys");
  await expect(
    page.getByRole("heading", { level: 2, name: "Api keys", exact: true }),
  ).toBeVisible();
  await page.goBack();
  await expect(page.getByText("Api key details")).toBeVisible();
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);
});

test("a new api key's token is forgotten, and the admin told, when its page fails in a way that loading it again can't help", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/api-keys/create`);
  await page
    .getByLabel("Pretty name", { exact: true })
    .fill(uniqueLabel("E2E key").slice(0, 25));
  await page.getByLabel("Swedish description", { exact: true }).fill("E2E");
  await page.getByLabel("English description", { exact: true }).fill("E2E");

  // The key's page is refused, right after the key is created: loading it again would be too.
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/GetApiKey",
    (route) =>
      route.fulfill({
        status: 403,
        contentType: "application/json",
        body: JSON.stringify({
          code: "permission_denied",
          message: "Not for you",
        }),
      }),
    { times: 1 },
  );
  await page.getByRole("button", { name: "Create api key" }).click();
  await expect(
    page.getByRole("heading", { name: "403 - Unauthorized" }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Try again", exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByRole("alert").filter({
      hasText:
        "The new api key token was not shown, and can't be shown again. Make a new one.",
    }),
  ).toBeVisible();

  // Forgotten: loading the page now shows the key without its token.
  await page.reload();
  await expect(page.getByText("Api key details")).toBeVisible();
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);
});

test("a new api key's token is forgotten, and the admin told, when its page is not found, which the page shows itself", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/api-keys/create`);
  await page
    .getByLabel("Pretty name", { exact: true })
    .fill(uniqueLabel("E2E key").slice(0, 25));
  await page.getByLabel("Swedish description", { exact: true }).fill("E2E");
  await page.getByLabel("English description", { exact: true }).fill("E2E");

  // The new key is gone by the time its page loads, as when it was deleted meanwhile: the page of
  // an api key shows "not found" itself, not with the error of a page.
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/GetApiKey",
    (route) =>
      route.fulfill({
        status: 404,
        contentType: "application/json",
        body: JSON.stringify({
          code: "not_found",
          message: "Api key not found",
        }),
      }),
    { times: 1 },
  );
  await page.getByRole("button", { name: "Create api key" }).click();
  await expect(
    page.getByRole("heading", { name: "404 - Not Found" }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Try again", exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByRole("alert").filter({
      hasText:
        "The new api key token was not shown, and can't be shown again. Make a new one.",
    }),
  ).toBeVisible();

  // Forgotten: loading the page again shows the key without its token.
  await page.reload();
  await expect(page.getByText("Api key details")).toBeVisible();
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);
});
