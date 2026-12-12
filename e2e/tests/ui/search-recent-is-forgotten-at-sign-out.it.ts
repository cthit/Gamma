import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

// The search remembers what was chosen in it, in the browser. On a shared computer, the next
// person to sign in must not see whom the previous one looked up, however their session ended.

/** Looks Dwight up with the search and opens his page, which the search then shows as recent. */
async function lookUpDwight(page: Page): Promise<void> {
  await page.keyboard.press("ControlOrMeta+k");
  await page
    .getByRole("combobox", { name: "Search everywhere" })
    .fill("Schrute");
  await page
    .getByRole("option", { name: /Dwight Schrute/ })
    .first()
    .click();
  await page.waitForURL(/\/users\/[^/]+$/);

  await page.keyboard.press("ControlOrMeta+k");
  await expect(
    page
      .getByRole("group", { name: "Recent" })
      .getByRole("option", { name: /Dwight Schrute/ }),
  ).toBeVisible();
  await page.keyboard.press("Escape");
}

/** The recent searches as this browser stores them, or null when it stores none. */
async function storedRecent(page: Page): Promise<string | null> {
  return page.evaluate(() => localStorage.getItem("gamma-search-recent"));
}

/** Opens the search before anything is typed, and checks that it shows nothing as recent. */
async function expectNoRecent(page: Page): Promise<void> {
  await page.keyboard.press("ControlOrMeta+k");
  await expect(page.getByRole("group", { name: "Pages" })).toBeVisible();
  await expect(page.getByRole("group", { name: "Recent" })).toBeHidden();
  await expect(
    page.getByRole("option", { name: /Dwight Schrute/ }),
  ).toBeHidden();
}

test("the next person to sign in doesn't see what was looked up before logging out", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await lookUpDwight(page);
  expect(await storedRecent(page)).not.toBeNull();

  // The page after the logout runs no script until it is let through: the logout form itself
  // forgot the searches, not the next page finding that no one is signed in.
  let letThrough = () => {
    // Replaced below.
  };
  const through = new Promise<void>((resolve) => {
    letThrough = resolve;
  });
  const isLoginPage = (url: string) => new URL(url).pathname === "/login";
  await page.route("**/assets/**", async (route) => {
    const sent = route.request();
    if (sent.resourceType() !== "script" || !isLoginPage(sent.frame().url())) {
      await route.fallback();
      return;
    }
    await through;
    await route.continue();
  });
  await page.getByRole("button", { name: "Logout" }).click();
  await page.waitForURL((url) => isLoginPage(url.href), {
    waitUntil: "commit",
  });
  expect(await storedRecent(page)).toBeNull();
  letThrough();
  // Waits for the held scripts to be let through, so that none is handled twice.
  await page.unrouteAll({ behavior: "wait" });
  await expect(page.getByLabel("Cid or email", { exact: true })).toBeVisible();

  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await expectNoRecent(page);
});

test("the next person to sign in doesn't see what was looked up in a session that ended without logging out", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await lookUpDwight(page);
  // The session ends without the logout form, such as when it expires.
  await page.context().clearCookies();

  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await expectNoRecent(page);
});

test("a student can clear recent choices and closing search forgets unfinished text", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await lookUpDwight(page);
  await page.keyboard.press("ControlOrMeta+k");
  await page.getByRole("button", { name: "Clear recent searches" }).click();
  await expect(page.getByRole("group", { name: "Recent" })).toBeHidden();
  expect(await storedRecent(page)).toBeNull();
  const query = page.getByRole("combobox", { name: "Search everywhere" });
  await query.fill("Pam");
  await page.keyboard.press("ControlOrMeta+k");
  await expect(query).toBeHidden();
  await expectNoRecent(page);
  await expect(query).toHaveValue("");
});
