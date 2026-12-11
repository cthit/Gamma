import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

test("a wrong current password is reported on the current password, however short", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await page.getByRole("button", { name: "Change password" }).click();
  const current = page.getByLabel("Current password", { exact: true });
  const newPassword = page.getByLabel("New password", { exact: true });
  await page
    .getByLabel("Confirm new password", { exact: true })
    .fill("New-password-1337");
  await newPassword.fill("New-password-1337");

  // Shorter than any valid password, then one that is valid but wrong.
  for (const wrong of ["short", "wrong-password-1337"]) {
    await current.fill(wrong);
    await page.getByRole("button", { name: "Save new password" }).click();
    await expect(page.getByText("Passwords not correct")).toBeVisible();
    await expect(current).toHaveAttribute("aria-invalid", "true");
    await expect(newPassword).not.toHaveAttribute("aria-invalid", "true");
  }

  // The password is unchanged, and the session still signed in.
  await expect(page).toHaveURL((url) => url.pathname === "/");
  await expect(page.getByText("Hey, Pam-Pam!")).toBeVisible();
});
