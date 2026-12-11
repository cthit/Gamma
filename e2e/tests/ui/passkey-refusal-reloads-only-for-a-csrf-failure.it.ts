import type { Page, Request } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { callHeaders } from "../../helpers/rpc";

// The passkey endpoints are called with fetch. A 403 for a CSRF token that is no longer the
// session's makes the page load again for a new one; any other 403 is an error to show.

/** The paths of the pages that the tab loads from now on. */
function pageLoads(page: Page): string[] {
  const loads: string[] = [];
  page.on("request", (request: Request) => {
    if (request.isNavigationRequest() && request.frame() === page.mainFrame())
      loads.push(new URL(request.url()).pathname);
  });
  return loads;
}

test("a passkey request that Gamma refuses for its CSRF token says so", async ({
  page,
  gamma,
}) => {
  await page.goto(`${gamma.url}/login`);
  await expect(
    page.getByRole("button", { name: "Sign in with a passkey" }),
  ).toBeEnabled();

  const refused = await page.request.post(
    `${gamma.url}/webauthn/authenticate/options`,
    {
      headers: { ...callHeaders(gamma.url), "X-CSRF-TOKEN": "stale" },
      maxRedirects: 0,
    },
  );
  expect(refused.status()).toBe(403);
  expect(refused.headers()["x-gamma-csrf-rejected"]).toBe("true");
});

test("a passkey request refused for another reason shows an error instead of loading the page again", async ({
  page,
  gamma,
}) => {
  await page.goto(`${gamma.url}/login`);
  const signIn = page.getByRole("button", { name: "Sign in with a passkey" });
  await expect(signIn).toBeEnabled();
  const loads = pageLoads(page);

  await page.route("**/webauthn/authenticate/options", (route) =>
    route.fulfill({ status: 403, body: "Forbidden" }),
  );
  await signIn.click();
  await expect(page.getByRole("alert")).toContainText(
    "That didn't work. Try again.",
  );
  expect(loads).toEqual([]);

  // A refusal for the CSRF token loads the page again, for a new one.
  await page.unrouteAll();
  await page.route("**/webauthn/authenticate/options", (route) =>
    route.fulfill({
      status: 403,
      headers: { "X-Gamma-Csrf-Rejected": "true" },
      body: "Forbidden",
    }),
  );
  await Promise.all([
    page.waitForRequest(
      (request) =>
        request.isNavigationRequest() && request.frame() === page.mainFrame(),
    ),
    signIn.click(),
  ]);
  expect(loads).toEqual(["/login"]);
});
