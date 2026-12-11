import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

test("an admin recovery link without its token says the link doesn't work", async ({
  page,
  gamma,
}) => {
  const response = await page.goto(`${gamma.url}/admin-recovery`);
  expect(response?.status()).toBe(200);
  await expect(
    page.getByRole("heading", { name: "Recovery link no longer valid" }),
  ).toBeVisible();
});
