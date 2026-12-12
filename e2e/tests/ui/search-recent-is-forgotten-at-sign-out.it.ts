import { signal } from "../../helpers/hold-calls";
import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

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

async function storedRecent(page: Page): Promise<string | null> {
  return page.evaluate(() => localStorage.getItem("gamma-search-recent"));
}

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

  const { promise: through, resolve: letThrough } = signal();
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
  await page.goto("about:blank");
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
