import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { allowClipboard, expectCopies } from "../../helpers/clipboard";

const digitGroupId = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const digitSuperGroupId = "aed27030-ad90-4526-855c-1e909b1dcecb";

test("group identifiers stay out of the admin view until technical details are opened", async ({
  page,
  context,
  gamma,
}) => {
  await allowClipboard(context, gamma.url);
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  for (const [path, id, label] of [
    ["groups", digitGroupId, "group"],
    ["super-groups", digitSuperGroupId, "super group"],
  ] as const) {
    await page.goto(gamma.url + "/" + path + "/" + id);
    const disclosure = page.getByText("Technical details", { exact: true });
    const copy = page.getByRole("button", {
      name: "Copy " + label + " id",
      exact: true,
    });
    const value = page.getByText(id, { exact: true });
    await expect(disclosure).toBeVisible();
    await expect(value).toBeHidden();
    await expect(copy).toHaveCount(0);
    await disclosure.press("Enter");
    await expect(value).toBeVisible();
    await expectCopies(page, copy, id);
    await disclosure.click();
    await expect(value).toBeHidden();
    await expect(copy).toHaveCount(0);
  }

  await expect(
    page.getByText("Swedish description", { exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByText("English description", { exact: true }),
  ).toHaveCount(0);
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await expect(
    page.getByLabel("Swedish description", { exact: true }),
  ).toBeVisible();
  await expect(
    page.getByLabel("English description", { exact: true }),
  ).toBeVisible();
});
