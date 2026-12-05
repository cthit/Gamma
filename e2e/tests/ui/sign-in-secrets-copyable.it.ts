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

  const secret = (
    await page
      .getByLabel("Key to enter in the app", { exact: true })
      .innerText()
  ).trim();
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

  const recoveryKey = (
    await page.getByLabel("Your recovery key", { exact: true }).innerText()
  ).trim();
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

  await issueAdminRecoveryLink(page, gamma, "jhalpert");

  const article = articleByHeading(page, "How the user signs in");
  const link = (await article.getByRole("code").innerText()).trim();
  expect(link).toContain("/admin-recovery?token=");
  await expectCopies(
    page,
    article.getByRole("button", { name: "Copy recovery link" }),
    link,
  );
});
