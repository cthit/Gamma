import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";

test("given an admin user when editing a created post then updated values are shown", async ({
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

  const svName = uniqueLabel("E2E Sv Edit Post");
  const enName = uniqueLabel("E2E En Edit Post");
  const emailPrefix = uniqueCid("ep");

  await page.goto(`${gamma.url}/posts/create`, { timeout: 30000 });
  await page.getByLabel("Swedish name", { exact: true }).fill(svName);
  await page.getByLabel("English name", { exact: true }).fill(enName);
  await page.getByLabel("Email prefix", { exact: true }).fill(emailPrefix);

  await Promise.all([
    page.waitForURL("**/posts/*", { timeout: 15000 }),
    page.getByRole("button", { name: "Create" }).click(),
  ]);

  const updatedEnName = uniqueLabel("E2E En Updated Post");

  await page.getByRole("button", { name: "Edit post" }).click();
  await page.getByLabel("English name", { exact: true }).fill(updatedEnName);

  await Promise.all([
    page.waitForURL("**/posts/*", { timeout: 15000 }),
    page.getByRole("button", { name: "Save" }).click(),
  ]);

  await expect(
    page.getByRole("heading", { level: 2, name: updatedEnName, exact: true }),
  ).toBeVisible({ timeout: 10000 });
});
