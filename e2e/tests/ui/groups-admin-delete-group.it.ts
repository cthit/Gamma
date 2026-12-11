import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";
import { openCreateGroupForm } from "../../helpers/groups";

test("given an admin user when deleting a created group then the group is removed", async ({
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
  const prettyName = uniqueLabel("E2E Group Delete");

  await openCreateGroupForm(page, gamma.url);
  await page.getByLabel("Name", { exact: true }).fill(groupName);
  await page.getByLabel("Pretty name", { exact: true }).fill(prettyName);

  await Promise.all([
    page.waitForURL("**/groups/*", { timeout: 15000 }),
    page.getByRole("button", { name: "Create" }).click(),
  ]);

  await expect(
    page.getByRole("heading", { level: 2, name: prettyName, exact: true }),
  ).toBeVisible({ timeout: 10000 });

  await page.getByRole("button", { name: "Delete" }).click();
  await Promise.all([
    page.waitForURL("**/groups", { timeout: 15000 }),
    page
      .getByRole("alertdialog")
      .getByRole("button", { name: "Delete", exact: true })
      .click(),
  ]);

  await expect(page.getByText(prettyName)).toHaveCount(0);
});
