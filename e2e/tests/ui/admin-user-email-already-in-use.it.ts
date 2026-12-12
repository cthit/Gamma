import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

test("an admin giving a user the email of another account is told so at the email field, in any letter case", async ({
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
  await page.goto(`${gamma.url}/users`);
  await personWithText(page, "jhalpert").getByRole("link").first().click();
  await page.getByRole("button", { name: "Edit user" }).click();

  const email = page.getByLabel("Email", { exact: true });
  await email.fill("PBeesly@Example.org");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Email is already in use")).toBeVisible();
  await expect(page.getByText("User updated")).toHaveCount(0);

  await email.fill("big.tuna.free@example.com");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("User updated")).toBeVisible();
});
