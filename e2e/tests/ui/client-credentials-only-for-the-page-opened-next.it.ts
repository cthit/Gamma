import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueLabel } from "../../helpers/strings";
import type { Page } from "@playwright/test";

/** The link in the menu, as the client's page has a link back to the list too. */
function yourClients(page: Page) {
  return page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients", exact: true });
}

// A new client's secret is handed to its page in memory, for the navigation that opens it. When
// that page fails to load, its error offers to load it again, but once the user goes elsewhere,
// the secret must not turn up when the client is opened later.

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

  // The connection drops while the new client's page loads.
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

  // Later, in the same tab, the user goes elsewhere and then opens the client.
  await yourClients(page).click();
  await page.getByRole("link", { name: prettyName }).click();
  await expect(page.getByText("Client details")).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Credentials", exact: true }),
  ).toHaveCount(0);
  await expect(page.getByText("will not be shown again")).toHaveCount(0);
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

  // Going elsewhere and back opens the client without it.
  await yourClients(page).click();
  await page.getByRole("link", { name: prettyName }).click();
  await expect(page.getByText("Client details")).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Credentials", exact: true }),
  ).toHaveCount(0);
});
