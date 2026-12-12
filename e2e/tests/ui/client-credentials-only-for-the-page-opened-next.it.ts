import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueLabel } from "../../helpers/strings";
import type { Page } from "@playwright/test";

function yourClients(page: Page) {
  return page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients", exact: true });
}

test("a new client's secret is forgotten when its page fails to load and the user goes elsewhere, and not shown when the client is opened later", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "mscott", "password1337", "Boss");
  const prettyName = uniqueLabel("E2E Lost Secret");

  await yourClients(page).click();
  await page.getByRole("link", { name: "Create client" }).click();
  await page.getByLabel("Pretty name", { exact: true }).fill(prettyName);
  await page
    .getByLabel("Swedish description", { exact: true })
    .fill("E2E svensk beskrivning");
  await page
    .getByLabel("English description", { exact: true })
    .fill("E2E english description");
  await page
    .getByLabel("Redirect url", { exact: true })
    .fill("https://example.org/callback");

  await page.route("**/rpc/gamma.web.v1.ClientsService/GetClient", (route) =>
    route.abort("connectionreset"),
  );
  await page.getByRole("button", { name: "Create" }).click();
  await expect(page).toHaveURL(/\/clients\/[0-9a-f-]{36}$/);
  await expect(
    page.getByRole("heading", { name: "This page could not be loaded" }),
  ).toBeVisible();
  await expect(
    page.getByText("If you go elsewhere, it can't be shown again."),
  ).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Credentials", exact: true }),
  ).toHaveCount(0);
  await page.unrouteAll();

  await yourClients(page).click();
  await page.getByRole("link", { name: prettyName }).click();
  await expect(page.getByText("Client details")).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Credentials", exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "Show client secret", exact: true }),
  ).toHaveCount(0);
});

test("a new client's page shows its secret once", async ({ page, gamma }) => {
  await login(page, gamma.url, "mscott", "password1337", "Boss");
  const prettyName = uniqueLabel("E2E Shown Secret");

  await yourClients(page).click();
  await page.getByRole("link", { name: "Create client" }).click();
  await page.getByLabel("Pretty name", { exact: true }).fill(prettyName);
  await page
    .getByLabel("Swedish description", { exact: true })
    .fill("E2E svensk beskrivning");
  await page
    .getByLabel("English description", { exact: true })
    .fill("E2E english description");
  await page
    .getByLabel("Redirect url", { exact: true })
    .fill("https://example.org/callback");
  await page.getByRole("button", { name: "Create" }).click();
  await expect(
    page.getByRole("heading", { name: "Credentials", exact: true }),
  ).toBeVisible();

  await yourClients(page).click();
  await page.getByRole("link", { name: prettyName }).click();
  await expect(page.getByText("Client details")).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Credentials", exact: true }),
  ).toHaveCount(0);
});
