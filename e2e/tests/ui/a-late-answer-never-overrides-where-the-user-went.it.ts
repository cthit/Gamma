import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { holdCalls } from "../../helpers/hold-calls";
import { currentTimeStep, totpCode } from "../../helpers/totp";

// An action leads the user elsewhere once it is done, such as to the next step, only while the user
// is still where it started. A user who has clicked a link meanwhile goes there, also while the
// page that the link opens is still loading and the page of the action is still on the screen.

/** Lets the page run for a while, for anything it would do by then to show. */
async function settle(page: Page): Promise<void> {
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
}

test("turning on an authenticator app doesn't lead away from a page the user is opening", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();
  const secret = (
    await page
      .getByLabel("Key to enter in the app", { exact: true })
      .innerText()
  ).replace(/\s/g, "");
  await page
    .getByLabel("Code from the app", { exact: true })
    .fill(totpCode(secret, currentTimeStep()));

  const releaseTurnOn = await holdCalls(
    page,
    "SignInMethodsService/ConfirmTotp",
  );
  const releaseGroups = await holdCalls(
    page,
    "GroupsService/GetGroupsOverview",
  );
  await page.getByRole("button", { name: "Turn on" }).click();
  // The user goes elsewhere while it is turned on: the groups start to load.
  await page.getByRole("link", { name: "Groups", exact: true }).click();
  // The answer arrives while the groups still load, within the router's pending delay, while the
  // step is still on the screen.
  const answered = page.waitForResponse((response) =>
    response
      .url()
      .endsWith("/rpc/gamma.web.v1.SignInMethodsService/ConfirmTotp"),
  );
  releaseTurnOn();
  expect((await answered).ok()).toBe(true);
  await settle(page);
  expect(new URL(page.url()).pathname).toBe("/groups");

  releaseGroups();
  await expect(
    page.getByRole("heading", { level: 2, name: "Groups", exact: true }),
  ).toBeVisible();
  await settle(page);
  expect(new URL(page.url()).pathname).toBe("/groups");
});
