import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { createApiKeyViaUi } from "../../helpers/api-keys";
import { adminCredentials } from "../../helpers/gamma";
import { uniqueLabel } from "../../helpers/strings";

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
