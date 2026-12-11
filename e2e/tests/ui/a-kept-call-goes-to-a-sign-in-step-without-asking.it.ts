import type { Dialog, Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { redirectAnswer } from "../../helpers/rpc";

// While a call runs whose answer is shown once, such as resetting how a user signs in, the page
// keeps the user on it, and asks before it is closed. But Gamma answers a call that needs a sign-in
// step, such as confirming an old sign-in, or a new CSRF token, before it does anything: nothing was
// made, and the page goes to the step without asking, and without being stuck should it stay.

/**
 * The types of the dialogs that the page opens from now on. Confirms are accepted; anything else,
 * such as a beforeunload dialog that asks before leaving, is dismissed, as a user who stays would.
 */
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
  // Gamma answers as it does when the admin's sign-in is no longer recent: with the step that
  // confirms it, before it resets anything.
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
  await articleByHeading(page, "How the user signs in")
    .getByRole("button", { name: "Reset sign-in and generate recovery link" })
    .click();
  await page.waitForURL((url) => url.pathname === "/login/confirm");
  expect(dialogs).toEqual(["confirm"]);
});

test("resetting a user's sign-in with a token that is no longer the session's loads the page again without asking", async ({
  page,
  gamma,
}) => {
  await openJimAsAdmin(page, gamma);
  const path = new URL(page.url()).pathname;
  // The call sends a token that is not the session's: Gamma answers that the page must be loaded
  // again for a new one, before it resets anything.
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
  await articleByHeading(page, "How the user signs in")
    .getByRole("button", { name: "Reset sign-in and generate recovery link" })
    .click();
  await reloaded;
  expect(new URL(page.url()).pathname).toBe(path);
  const reset = articleByHeading(page, "How the user signs in").getByRole(
    "button",
    { name: "Reset sign-in and generate recovery link" },
  );
  await expect(reset).toBeEnabled();
  expect(dialogs).toEqual(["confirm"]);
  // Nothing was reset, and the page works: links lead elsewhere.
  await expect(
    articleByHeading(page, "How the user signs in").getByRole("code"),
  ).toHaveCount(0);
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.waitForURL((url) => url.pathname === "/");
});
