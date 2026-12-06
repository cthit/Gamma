import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";
import { openCreateGroupForm } from "../../helpers/groups";

test("given an admin user when creating a group then it is visible in groups and details", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  const groupName = uniqueCid("grp");
  const prettyName = uniqueLabel("E2E Group Pretty");

  await openCreateGroupForm(page, gamma.url);
  await expect(page.getByText("Create group")).toBeVisible({
    timeout: 10000,
  });

  await page.getByLabel("Name", { exact: true }).fill(groupName);
  await page.getByLabel("Pretty name", { exact: true }).fill(prettyName);
  const superGroup = page.getByRole("combobox", {
    name: "Super group",
    exact: true,
  });
  const superGroupName = (
    await superGroup.getByRole("option", { selected: true }).innerText()
  ).trim();

  await Promise.all([
    page.waitForURL("**/groups/*", { timeout: 15000 }),
    page.getByRole("button", { name: "Create" }).click(),
  ]);

  await expect(
    page.getByRole("heading", { level: 2, name: prettyName, exact: true }),
  ).toBeVisible({ timeout: 10000 });

  // The group's page links to its super group, where it has a spread of its own.
  await page
    .getByRole("main")
    .getByRole("link", { name: superGroupName, exact: true })
    .first()
    .click();
  await expect(
    page.getByRole("region", { name: prettyName, exact: true }),
  ).toBeVisible({ timeout: 10000 });
});
