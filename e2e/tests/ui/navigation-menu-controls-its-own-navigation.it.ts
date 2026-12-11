import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

// The navigation is beside the page on wide screens, and in a menu on narrow ones. Both are in the
// page while the menu is open, so they must not share ids: the menu button controls the menu's
// navigation, and each list of admin pages is named by its own heading.

test("the menu button controls the navigation in the menu, which shares no ids with the other", async ({
  page,
  gamma,
}) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  // The open menu hides the rest of the page from assistive technology, the button too.
  const button = page.getByRole("button", {
    name: "Menu",
    includeHidden: true,
  });
  await button.click();
  const menu = page.getByRole("dialog", { name: "Menu" });
  const menuNavigation = menu.getByRole("navigation", { name: "Main" });
  await expect(menuNavigation).toBeVisible();
  await expect(button).toHaveAttribute("aria-expanded", "true");
  await expect(button).toHaveAttribute("aria-controls", /\S/);
  const controls = (await button.getAttribute("aria-controls")) ?? "";
  await expect(menuNavigation).toHaveAttribute("id", controls);

  const navigations = page.getByRole("navigation", {
    name: "Main",
    includeHidden: true,
  });
  await expect(navigations).toHaveCount(2);
  const navigationIds = await Promise.all(
    [0, 1].map((index) => navigations.nth(index).getAttribute("id")),
  );
  expect(navigationIds.filter((id) => id === controls)).toHaveLength(1);

  const adminHeadings = page.getByRole("heading", {
    name: "Admin",
    exact: true,
    includeHidden: true,
  });
  await expect(adminHeadings).toHaveCount(2);
  const headingIds = await Promise.all(
    [0, 1].map((index) => adminHeadings.nth(index).getAttribute("id")),
  );
  expect(new Set(headingIds).size).toBe(2);
  await expect(menu.getByRole("list", { name: "Admin" })).toBeVisible();
});
