import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";

test("New group on a super group made after the group form was first opened starts with that super group", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );
  const superGroupField = page.getByLabel("Super group", { exact: true });

  await page.goto(`${gamma.url}/groups`);
  await page.getByRole("link", { name: "New group", exact: true }).click();
  await expect(superGroupField).toBeVisible();
  await page.goBack();

  const prettyName = uniqueLabel("Fresh Super Group");
  await page
    .getByRole("link", { name: "New super group", exact: true })
    .click();
  await page.getByLabel("Name", { exact: true }).fill(uniqueCid("fresh"));
  await page.getByLabel("Pretty name", { exact: true }).fill(prettyName);
  await page
    .getByLabel("Swedish description", { exact: true })
    .fill("Ny supergrupp");
  await page
    .getByLabel("English description", { exact: true })
    .fill("New super group");
  await page
    .getByRole("combobox", { name: "Type", exact: true })
    .selectOption({ index: 0 });
  await page.getByRole("button", { name: "Create" }).click();
  await expect(
    page.getByRole("heading", { level: 2, name: prettyName, exact: true }),
  ).toBeVisible();

  await expect(page).toHaveURL(/\/super-groups\/[0-9a-f-]{36}$/);
  const superGroupId = new URL(page.url()).pathname.split("/").pop() ?? "";

  await page.getByRole("link", { name: "New group", exact: true }).click();
  await expect(superGroupField).toHaveValue(superGroupId);
  await expect(
    superGroupField.getByRole("option", { name: prettyName, exact: true }),
  ).toBeAttached();
});
