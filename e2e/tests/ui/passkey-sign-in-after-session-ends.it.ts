import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import { addPasskey, signInWithPasskey } from "../../helpers/passkeys";

test("the passkey button works again after the session behind an open sign-in page ends", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await addPasskey(page, "Phone");
  await expect(page).toHaveURL(/done=passkey-added/, { timeout: 15000 });
  await logout(page);

  await page.goto(`${gamma.url}/login`);
  const passkey = page.getByRole("button", { name: "Sign in with a passkey" });
  await expect(passkey).toBeEnabled();
  await page.context().clearCookies();

  const [refused] = await Promise.all([
    page.waitForResponse(`${gamma.url}/webauthn/authenticate/options`),
    page.waitForEvent("load"),
    passkey.click(),
  ]);
  expect(refused.status()).toBe(403);
  expect(refused.headers()["x-gamma-csrf-rejected"]).toBe("true");
  await expect(page).toHaveURL(/\/login$/);
  await expect(passkey).toBeEnabled();

  await signInWithPasskey(page);
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible({
    timeout: 10000,
  });
});
