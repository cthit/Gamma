import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

test("Enter on the search buttons closes search or clears recent searches instead of opening the highlighted result", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const search = page.getByRole("combobox", { name: "Search everywhere" });
  const recent = page.getByRole("group", { name: "Recent" });

  await page.keyboard.press("ControlOrMeta+k");
  await search.fill("Schrute");
  await page
    .getByRole("option", { name: /Dwight Schrute/ })
    .first()
    .click();
  await page.waitForURL(/\/users\/[^/]+$/);
  await page.getByRole("link", { name: "Home", exact: true }).first().click();
  await page.waitForURL((url) => url.pathname === "/");

  await page.keyboard.press("ControlOrMeta+k");
  await search.fill("Schrute");
  await expect(
    page.getByRole("option", { name: /Dwight Schrute/ }).first(),
  ).toBeVisible();
  await page.getByRole("button", { name: "Close search" }).focus();
  await page.keyboard.press("Enter");
  await expect(search).toBeHidden();
  expect(new URL(page.url()).pathname).toBe("/");

  await page.keyboard.press("ControlOrMeta+k");
  await expect(
    recent.getByRole("option", { name: /Dwight Schrute/ }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Clear recent searches" }).focus();
  await page.keyboard.press("Enter");
  await expect(recent).toBeHidden();
  await expect(search).toBeFocused();
  expect(new URL(page.url()).pathname).toBe("/");
});
