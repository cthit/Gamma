import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import {
  issueAdminRecoveryLink,
  startAdminRecovery,
} from "../../helpers/admin-recovery";
import { clickWithTheMouse, holdCalls } from "../../helpers/hold-calls";

// A step of setting up sign-in is a card whose form saves with it: while it saves, everything on
// the card does nothing, the links of its footer too, such as going back to the recovery key while
// it is being confirmed.

test("the recovery key can't be shown again while it is being confirmed", async ({
  page,
  browser,
  gamma,
}) => {
  const link = await issueAdminRecoveryLink(page, gamma, "jhalpert");
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const user = await ctx.newPage();
    await startAdminRecovery(user, link);
    await user.getByRole("button", { name: "Create a recovery key" }).click();
    const key = (
      await user.getByLabel("Your recovery key", { exact: true }).innerText()
    ).trim();
    await user.getByRole("link", { name: "I have saved it" }).click();
    await expect(
      user.getByRole("heading", { name: "Type your recovery key" }),
    ).toBeVisible();
    await user.getByLabel("Recovery key", { exact: true }).fill(key);

    const release = await holdCalls(
      user,
      "SignInSetupService/ConfirmSignInSetupRecoveryKey",
    );
    await user.getByRole("button", { name: "Confirm", exact: true }).click();
    await expect(
      user.getByRole("button", { name: "Confirm", exact: true }),
    ).toBeDisabled();
    const showAgain = user.getByRole("link", { name: "Show the key again" });
    await expect(showAgain).toHaveAttribute("aria-disabled", "true");
    // A click on it does nothing meanwhile.
    const url = user.url();
    await clickWithTheMouse(user, showAgain);
    await user.evaluate(
      () => new Promise((resolve) => window.setTimeout(resolve, 500)),
    );
    expect(user.url()).toBe(url);

    release();
    await expect(user).toHaveURL(/\/sign-in-setup$/);
    await expect(
      user.getByRole("button", { name: "Use a password" }),
    ).toBeVisible();
  } finally {
    await ctx.close();
  }
});
