import type { Page, Request } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

// A call whose CSRF token is no longer the session's makes the page load again, for a new token.
// Should the new token fail as well, loading it again would only repeat that, without end. Once the
// new token has worked, the page may load itself again for a later change of the session.

/** The paths of the pages that the tab loads from now on. */
function pageLoads(page: Page): string[] {
  const loads: string[] = [];
  page.on("request", (request: Request) => {
    if (request.isNavigationRequest() && request.frame() === page.mainFrame())
      loads.push(new URL(request.url()).pathname);
  });
  return loads;
}

test("a page whose token keeps failing is loaded again once, then says so", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  // Every call but the session's, which hands out the token, sends one that is not the session's.
  await page.route(
    (url) =>
      url.pathname.startsWith("/rpc/") &&
      !url.pathname.endsWith(".SessionService/GetSession"),
    (route) =>
      route.continue({
        headers: { ...route.request().headers(), "x-csrf-token": "stale" },
      }),
  );
  const loads = pageLoads(page);

  await page.goto(`${gamma.url}/groups`);
  await expect(
    page.getByText(
      "Gamma could not renew your session for this page. Reload the page to try again.",
    ),
  ).toBeVisible();
  // The page it was opened at, then once more for a new token, and no more: the page that says
  // so has stopped loading itself.
  expect(loads).toEqual(["/groups", "/groups"]);

  // Once the token works again, reloading the page shows it.
  await page.unrouteAll();
  await page.reload();
  await expect(
    page.getByText("Gamma could not renew your session for this page."),
  ).toHaveCount(0);
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  await expect(page).toHaveURL((url) => url.pathname === "/groups");
});

/** The next call of `method` sends a token that is not the session's. */
async function staleOnce(page: Page, method: string): Promise<void> {
  await page.route(
    (url) => url.pathname.endsWith(`.${method}`),
    (route) =>
      route.continue({
        headers: { ...route.request().headers(), "x-csrf-token": "stale" },
      }),
    { times: 1 },
  );
}

test("a page loaded again for a new token that works loads itself again for a later one", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const loads = pageLoads(page);

  // The page's list fails, so the page loads again, and its new token works.
  await staleOnce(page, "PeopleService/ListPeople");
  await page.goto(`${gamma.url}/users`);
  await expect(page.getByRole("heading", { name: "People" })).toBeVisible();
  expect(loads).toEqual(["/users", "/users"]);

  // Later, a call of the same page fails: the page loads itself again, as the first time.
  await staleOnce(page, "SearchService/GetSearchIndex");
  await Promise.all([
    page.waitForEvent("load"),
    page.keyboard.press("ControlOrMeta+k"),
  ]);
  await expect(page.getByRole("heading", { name: "People" })).toBeVisible();
  await expect(
    page.getByText("Gamma could not renew your session for this page."),
  ).toHaveCount(0);
  expect(loads).toEqual(["/users", "/users", "/users"]);
});
