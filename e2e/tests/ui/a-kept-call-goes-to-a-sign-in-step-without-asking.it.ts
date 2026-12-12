import { confirmReset } from "../../helpers/credentials-dialog";
import type { Dialog, Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { redirectAnswer } from "../../helpers/rpc";

function dialogsOf(page: Page): string[] {
  const types: string[] = [];
  page.on("dialog", (dialog: Dialog) => {
    types.push(dialog.type());
    void (dialog.type() === "confirm" ? dialog.accept() : dialog.dismiss());
  });
  return types;
}

async function openJimAsAdmin(
  page: Page,
  gamma: Parameters<typeof adminCredentials>[0] & { url: string },
) {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/users`);
  await personWithText(page, "jhalpert").getByRole("link").first().click();
  await expect(
    page.getByRole("heading", { level: 2, name: "Big Tuna", exact: true }),
  ).toBeVisible();
}

test("resetting a user's sign-in with an old sign-in goes to the confirm step without asking to leave", async ({
  page,
  gamma,
}) => {
  await openJimAsAdmin(page, gamma);
  await page.route(
    "**/rpc/gamma.web.v1.PeopleService/ResetSignIn",
    (route) =>
      route.fulfill({
        status: 401,
        contentType: "application/json",
        body: redirectAnswer("/login/confirm"),
      }),
    { times: 1 },
  );
  const dialogs = dialogsOf(page);
  await confirmReset(page, "Reset sign-in");
  await page.waitForURL((url) => url.pathname === "/login/confirm");
  expect(dialogs).toEqual([]);
});

test("resetting a user's sign-in with a token that is no longer the session's loads the page again without asking", async ({
  page,
  gamma,
}) => {
  await openJimAsAdmin(page, gamma);
  const path = new URL(page.url()).pathname;
  await page.route(
    "**/rpc/gamma.web.v1.PeopleService/ResetSignIn",
    (route) =>
      route.continue({
        headers: { ...route.request().headers(), "x-csrf-token": "stale" },
      }),
    { times: 1 },
  );
  const dialogs = dialogsOf(page);
  const reloaded = page.waitForEvent("framenavigated", {
    predicate: (frame) => frame === page.mainFrame(),
    timeout: 15000,
  });
  await confirmReset(page, "Reset sign-in");
  await reloaded;
  expect(new URL(page.url()).pathname).toBe(path);
  const reset = articleByHeading(page, "How the user signs in").getByRole(
    "button",
    { name: "Reset sign-in" },
  );
  await expect(reset).toBeEnabled();
  expect(dialogs).toEqual([]);
  await expect(
    articleByHeading(page, "How the user signs in").getByRole("group", {
      name: "recovery link",
      exact: true,
    }),
  ).toHaveCount(0);
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.waitForURL((url) => url.pathname === "/");
});
