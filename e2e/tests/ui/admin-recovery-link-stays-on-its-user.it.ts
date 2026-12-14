import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { issueAdminRecoveryLink } from "../../helpers/admin-recovery";
import { articleByHeading } from "../../helpers/a11y";

test("a recovery link an admin generated for one user is never shown on another user's page", async ({
  page,
  gamma,
}) => {
  const link = await issueAdminRecoveryLink(page, gamma, "jhalpert");
  const token = new URL(link).searchParams.get("token") ?? "";
  expect(token).not.toBe("");

  await page.keyboard.press("ControlOrMeta+k");
  await page
    .getByRole("combobox", { name: "Search everywhere" })
    .fill("pbeesly");
  await page
    .getByRole("option", { name: /Pam Beesly/ })
    .first()
    .click();
  await expect(
    page.getByRole("heading", { level: 2, name: "Pam-Pam", exact: true }),
  ).toBeVisible();

  const card = articleByHeading(page, "How the user signs in");
  await expect(card).toBeVisible();
  await expect(
    card.getByRole("group", { name: "recovery link", exact: true }),
  ).toHaveCount(0);
  await expect(card.getByRole("status")).toHaveCount(0);
  expect(await page.content()).not.toContain(token);

  await page.goBack();
  await expect(
    page.getByRole("heading", { level: 2, name: "Big Tuna", exact: true }),
  ).toBeVisible();
  expect(await page.content()).not.toContain(token);
});
