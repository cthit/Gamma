import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import { adminCredentials } from "../../helpers/gamma";
import { finishAdminSignIn } from "../../helpers/passkeys";

test("login in with admin account", async ({ page, gamma }) => {
  const admin = adminCredentials(gamma);

  await page.goto(gamma.url, { timeout: 60000 });
  await expect(page.getByRole("heading", { name: "Gamma" })).toBeVisible({
    timeout: 60000,
  });

  await page.getByLabel("Cid or email", { exact: true }).fill(admin.cid);
  await page.getByLabel("Password", { exact: true }).fill(admin.password);

  await Promise.all([
    page.waitForURL((url) => url.pathname !== "/login", { timeout: 15000 }),
    page.getByRole("button", { name: "Login" }).click(),
  ]);

  await expect(
    page.getByRole("heading", { name: "Add a passkey to continue" }),
  ).toBeVisible();
  await finishAdminSignIn(page);

  await expect(page.getByText("Hey, admin!")).toBeVisible({ timeout: 10000 });
});
