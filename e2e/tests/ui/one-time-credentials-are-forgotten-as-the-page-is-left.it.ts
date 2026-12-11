import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { createApiKeyViaUi } from "../../helpers/api-keys";
import { adminCredentials } from "../../helpers/gamma";
import { uniqueLabel } from "../../helpers/strings";

// A new api key token is shown once. A browser may keep a page that is left for another site in its
// back-forward cache, and show it again as it was with the back button: the token too, although the
// card says it will never be shown again. So the page forgets it as the document is hidden, before
// the browser keeps it.
//
// Playwright's Chromium runs without the back-forward cache (--disable-back-forward-cache), so this
// sends the events that the browser sends the page as it keeps it and as it shows it again.

/**
 * Sends the page `pagehide`, as a browser does as it leaves the page, and tells whether the page
 * still shows `secret` right after the event, before the browser would go on to keep it.
 */
async function showsAfterPageHide(page: Page, secret: string) {
  return page.evaluate(async (shown) => {
    const browser = globalThis as unknown as {
      dispatchEvent: (event: unknown) => boolean;
      PageTransitionEvent: new (
        type: string,
        init: { persisted: boolean },
      ) => unknown;
      document: { body: { innerHTML: string } };
    };
    browser.dispatchEvent(
      new browser.PageTransitionEvent("pagehide", { persisted: true }),
    );
    // A browser renders what the event's listeners changed before it goes on: React renders a
    // change of a store it reads at once, in a microtask.
    await Promise.resolve();
    return browser.document.body.innerHTML.includes(shown);
  }, secret);
}

test("a new api key token is not shown again once the page is left for another document", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const { apiKeyToken } = await createApiKeyViaUi(page, gamma.url, {
    prettyName: uniqueLabel("E2E key").slice(0, 25),
    svDescription: "E2E",
    enDescription: "E2E",
    keyType: "INFO",
  });
  expect(apiKeyToken).not.toBe("");
  await expect(articleByHeading(page, "Credentials")).toBeVisible();

  expect(await showsAfterPageHide(page, apiKeyToken)).toBe(false);
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);

  // Shown again from the back-forward cache, the page is as it was kept: without the token.
  await page.evaluate(() => {
    const browser = globalThis as unknown as {
      dispatchEvent: (event: unknown) => boolean;
      PageTransitionEvent: new (
        type: string,
        init: { persisted: boolean },
      ) => unknown;
    };
    browser.dispatchEvent(
      new browser.PageTransitionEvent("pageshow", { persisted: true }),
    );
  });
  await expect(page.getByText("Api key details")).toBeVisible();
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);
  expect(await page.content()).not.toContain(apiKeyToken);
});
