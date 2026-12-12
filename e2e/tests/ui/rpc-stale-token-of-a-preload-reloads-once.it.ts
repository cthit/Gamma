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

test("a page opened during a preload whose token fails is loaded again once, then says so", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.route(
    (url) =>
      url.pathname.startsWith("/rpc/") &&
      !url.pathname.endsWith(".SessionService/GetSession"),
    async (route) => {
      const headers = route.request().headers();
      if (headers["x-gamma-page"] === undefined) {
        await new Promise((resolve) => setTimeout(resolve, 1500));
      }
      await route.continue({
        headers: { ...headers, "x-csrf-token": "stale" },
      });
    },
  );
  const loads = pageLoads(page);

  const groups = page.getByRole("link", { name: "Groups", exact: true });
  await Promise.all([
    page.waitForRequest((request) =>
      request.url().endsWith(".GroupsService/GetGroupsOverview"),
    ),
    groups.hover(),
  ]);
  await groups.click();

  await expect(
    page.getByText(
      "Gamma could not renew your session for this page. Reload the page to try again.",
    ),
  ).toBeVisible();
  await expect(page).toHaveURL((url) => url.pathname === "/groups");
  expect(loads).toEqual(["/groups"]);
});
