import type { Page, Request } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

// After a deploy, the files of the version that a tab loaded are gone, and Gamma answers them with
// 404. A page whose file is gone is loaded again, for the new version's files. Should that fail
// too, the page says so rather than loading itself again without end.

/** The files under /assets/ that the tab has loaded so far, and goes on to load. */
function assetsLoaded(page: Page): Set<string> {
  const assets = new Set<string>();
  page.on("request", (request: Request) => {
    const path = new URL(request.url()).pathname;
    if (path.startsWith("/assets/")) assets.add(path);
  });
  return assets;
}

/** The paths of the pages that the tab loads from now on. */
function pageLoads(page: Page): string[] {
  const loads: string[] = [];
  page.on("request", (request: Request) => {
    if (request.isNavigationRequest() && request.frame() === page.mainFrame())
      loads.push(new URL(request.url()).pathname);
  });
  return loads;
}

test("a page whose file is gone is loaded again, then says so", async ({
  page,
  gamma,
}) => {
  const loaded = assetsLoaded(page);
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  // The files of every page not opened yet are gone.
  const kept = new Set(loaded);
  await page.route(
    (url) => url.pathname.startsWith("/assets/") && !kept.has(url.pathname),
    (route) => route.fulfill({ status: 404, body: "" }),
  );
  const loads = pageLoads(page);

  await page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Groups", exact: true })
    .click();
  await expect(
    page.getByText(
      "This page could not be loaded. Reload the page to try again.",
    ),
  ).toBeVisible();
  await expect(page).toHaveURL((url) => url.pathname === "/groups");
  // The router loads the page again once for each file that failed, such as the page's own file
  // and a file it imports, and then says so: the page that says so no longer loads itself.
  expect(loads.length).toBeGreaterThanOrEqual(1);
  expect(loads.length).toBeLessThanOrEqual(2);
  expect(new Set(loads)).toEqual(new Set(["/groups"]));

  // With the files there again, the page loads.
  await page.unrouteAll();
  await page.reload();
  await expect(page.getByText("This page could not be loaded.")).toHaveCount(0);
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
});
