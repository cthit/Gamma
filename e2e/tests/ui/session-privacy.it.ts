import { login, logout } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { sql } from "../../helpers/sql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

test("Back cannot restore administrator data after demotion", async ({
  page,
  gamma,
  env,
}) => {
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.goto(gamma.url + "/data-deletion");
  const title = page.getByRole("heading", { name: "Data deletion requests" });
  await expect(title).toBeVisible();
  await page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "People", exact: true })
    .click();
  await expect(page).toHaveURL(gamma.url + "/users");
  await expect(title).toHaveCount(0);
  await sql(
    env.postgres,
    `DELETE FROM g_admin_user WHERE user_id = (SELECT user_id FROM g_user WHERE cid = '${admin.cid}')`,
  );
  await page.goBack();
  await expect(page.getByText("403 - Unauthorized")).toBeVisible();
  await expect(title).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Data deletion" })).toHaveCount(
    0,
  );
});

test("logging out in another tab closes the open profile editor", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  const editor = page.getByText("Editing your information");
  await expect(editor).toBeVisible();
  const other = await page.context().newPage();
  await other.goto(gamma.url);
  await logout(other);
  await expect(page.getByLabel("Cid or email", { exact: true })).toBeVisible();
  await expect(editor).toHaveCount(0);
  await expect(page.getByText("Hey, Big Tuna!")).toHaveCount(0);
});

test("a new login in a second tab replaces the previous account's view", async ({
  page,
  gamma,
}) => {
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.goto(gamma.url + "/data-deletion");
  const title = page.getByRole("heading", { name: "Data deletion requests" });
  await expect(title).toBeVisible();
  await page.context().clearCookies();
  const other = await page.context().newPage();
  await login(other, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  await expect(title).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Data deletion" })).toHaveCount(
    0,
  );
});
