import type { Page, Request } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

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
  expect(loads).toEqual(["/groups", "/groups"]);

  await page.unrouteAll();
  await page.reload();
  await expect(
    page.getByText("Gamma could not renew your session for this page."),
  ).toHaveCount(0);
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  await expect(page).toHaveURL((url) => url.pathname === "/groups");
});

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

  await staleOnce(page, "PeopleService/ListPeople");
  await page.goto(`${gamma.url}/users`);
  await expect(page.getByRole("heading", { name: "People" })).toBeVisible();
  expect(loads).toEqual(["/users", "/users"]);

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
