import { revealSecret } from "../../helpers/private-fields";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { allowClipboard, expectCopies } from "../../helpers/clipboard";
import { issueAdminRecoveryLink } from "../../helpers/admin-recovery";
import { currentTimeStep, totpCode } from "../../helpers/totp";

test("given a user setting up an authenticator app when they click the copy buttons then the app key and recovery key are copied", async ({
  page,
  context,
  gamma,
}) => {
  await allowClipboard(context, gamma.url);

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();

  const secret = await revealSecret(page, "authenticator app key");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.getByRole("code")).toHaveCount(0);
  await expect(
    page.getByRole("button", {
      name: "Show authenticator app key",
      exact: true,
    }),
  ).toBeFocused();
  await expectCopies(
    page,
    page.getByRole("button", { name: "Copy authenticator app key" }),
    secret,
  );

  await page
    .getByLabel("Code from the app", { exact: true })
    .fill(totpCode(secret.replace(/\s/g, ""), currentTimeStep()));
  await page.getByRole("button", { name: "Turn on" }).click();
  await expect(
    page.getByRole("heading", { name: "Save your recovery key" }),
  ).toBeVisible();

  const recoveryKey = await revealSecret(page, "recovery key");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.getByRole("code")).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "Show recovery key", exact: true }),
  ).toBeFocused();
  await expectCopies(
    page,
    page.getByRole("button", { name: "Copy recovery key" }),
    recoveryKey,
  );
});

test("given an admin who generated a recovery link when they click copy then the link is copied", async ({
  page,
  context,
  gamma,
}) => {
  await allowClipboard(context, gamma.url);

  const link = await issueAdminRecoveryLink(page, gamma, "jhalpert");

  const article = articleByHeading(page, "How the user signs in");
  expect(link).toContain("/admin-recovery?token=");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.getByRole("code")).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "Show recovery link", exact: true }),
  ).toBeFocused();
  await expectCopies(
    page,
    article.getByRole("button", { name: "Copy recovery link" }),
    link,
  );
});
