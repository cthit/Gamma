import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { readApiKeyCredentials } from "../../helpers/api-keys";
import { adminCredentials } from "../../helpers/gamma";
import { uniqueLabel } from "../../helpers/strings";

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

  await page.reload();
  await expect(page.getByText("Api key details")).toBeVisible();
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);
});
