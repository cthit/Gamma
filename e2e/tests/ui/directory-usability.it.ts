import type { Page } from "@playwright/test";
import { personWithText } from "../../helpers/a11y";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

async function fitsTheScreen(page: Page) {
  for (const width of [320, 390, 768, 1024, 1440]) {
    await page.setViewportSize({ width, height: 844 });
    await expect
      .poll(() =>
        page.evaluate(
          () => document.documentElement.scrollWidth - window.innerWidth,
        ),
      )
      .toBe(0);
  }
  await page.setViewportSize({ width: 390, height: 844 });
}

test("a student can explore people by group, return to their results and browse yearbooks on a phone", async ({
  page,
  gamma,
}) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  const main = page.getByRole("main");
  await fitsTheScreen(page);
  await main.getByRole("link", { name: /Find people/ }).click();
  const search = main.getByRole("searchbox");
  const group = main.getByRole("combobox", { name: "Filter by current group" });
  const sort = main.getByRole("combobox", { name: "Sort people by" });
  await expect(group).toBeVisible();
  await fitsTheScreen(page);
  await group.selectOption({ label: "styrIT" });
  await sort.selectOption({ label: "By last name" });
  const results = main
    .getByRole("list", { name: "People" })
    .getByRole("listitem");
  await expect(results.first()).toContainText("Pam Beesly");
  await expect(personWithText(page, "kmalone")).toHaveCount(0);
  await search.fill("Jim");
  await expect(results).toHaveCount(1);
  await results.getByRole("link", { name: "Jim Halpert" }).click();
  await expect(
    main.getByRole("heading", { name: "Big Tuna", exact: true }),
  ).toBeVisible();
  await expect(main).not.toContainText("@example.org");
  await expect(main.getByText("Pam Beesly", { exact: true })).toBeVisible();
  await expect(main.getByRole("button", { name: "Edit user" })).toHaveCount(0);
  await fitsTheScreen(page);
  await main.getByRole("link", { name: "People", exact: true }).click();
  await expect(search).toHaveValue("Jim");
  await expect(group.getByRole("option", { selected: true })).toHaveText(
    "styrIT",
  );
  await expect(sort).toHaveValue("lastName");
  await main.getByRole("button", { name: "Clear people search" }).click();
  await expect(search).toBeFocused();
  await group.selectOption("");
  await search.fill("digit");
  await expect(personWithText(page, "kmalone")).toBeVisible();
  await search.fill("unknown@example.org");
  await expect(main.getByText("No one matches your search.")).toBeVisible();
  expect(decodeURIComponent(page.url())).not.toContain("@");
  await page
    .getByRole("navigation", { name: "Directory", exact: true })
    .getByRole("link", { name: "Groups" })
    .click();
  await main.getByRole("link", { name: "Committees", exact: true }).click();
  await main.getByRole("searchbox").fill("digit");
  await main.getByRole("link", { name: "digIT", exact: true }).click();
  await expect(
    main.getByRole("heading", { name: "digIT", exact: true }),
  ).toBeVisible();
  await expect(
    main.getByRole("heading", { name: "2026", exact: true }),
  ).toBeVisible();
  await fitsTheScreen(page);
  await main.getByRole("link", { name: "Groups", exact: true }).click();
  await expect(main.getByRole("searchbox")).toHaveValue("digit");
  await expect(
    main.getByRole("link", { name: "Committees", exact: true }),
  ).toHaveAttribute("aria-current", "page");
});

test("cancel returns focus without deleting, and admins can review and undo a hidden change", async ({
  page,
  gamma,
}) => {
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.goto(gamma.url + "/users");
  await personWithText(page, "jhalpert")
    .getByRole("link", { name: "Jim Halpert" })
    .click();
  const trigger = page.getByRole("button", {
    name: "Delete user",
    exact: true,
  });
  const sent: string[] = [];
  page.on("request", (request) => {
    if (request.url().endsWith(".PeopleService/DeleteUser"))
      sent.push(request.url());
  });
  await trigger.click();
  const dialog = page.getByRole("alertdialog", { name: /Delete Jim/ });
  await expect(dialog.getByRole("button", { name: "Cancel" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(trigger).toBeFocused();
  expect(sent).toHaveLength(0);
  await page.goto(gamma.url + "/admins");
  const checkbox = page.getByRole("checkbox", { name: /Jim.*Halpert/ });
  await expect(checkbox).not.toBeChecked();
  await checkbox.check();
  const search = page.getByRole("searchbox");
  await search.fill("Dwight");
  await expect(checkbox).toBeHidden();
  await expect(page.getByText("1 unsaved change")).toBeVisible();
  await search.clear();
  await page
    .getByRole("combobox", { name: "Filter people" })
    .selectOption("changed");
  await expect(page.getByRole("checkbox")).toHaveCount(1);
  await expect(checkbox).toBeChecked();
  await page.getByRole("button", { name: "Undo changes" }).click();
  await expect(checkbox).not.toBeChecked();
  await expect(page.getByText("1 unsaved change")).toBeHidden();
});
