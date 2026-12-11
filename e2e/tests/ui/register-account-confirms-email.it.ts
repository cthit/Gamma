import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import {
  registrationCodeCount,
  signInCodeCount,
  waitForRegistrationCode,
} from "../../helpers/mail";
import { uniqueCid, uniqueEmail } from "../../helpers/strings";
import {
  confirmRegistrationEmail,
  giveRegistrationEmail,
  openRegistrationLink,
} from "../../helpers/registration";
import type { Page } from "@playwright/test";

/** A code mailed to an email that was changed since is turned down. */
async function expectCodeRejected(page: Page, oldCode: string, code: string) {
  // Codes are random: the new one can be the same, rarely.
  if (oldCode === code) return;
  await page.getByLabel("Six digit code", { exact: true }).fill(oldCode);
  await page.getByRole("button", { name: "Confirm email" }).click();
  await expect(page.getByText("That code wasn't right.")).toBeVisible();
}

test("a mistyped email can be changed before anything else is asked for", async ({
  page,
  gamma,
  env,
}) => {
  const { cid, link } = await openRegistrationLink(page, gamma, env.gotify);
  const nick = uniqueCid("nick");
  const password = `${uniqueCid("register")}pw`;
  const email = uniqueEmail("newuser");
  const mistyped = email.replace("@", "@typo-");

  // The whole email is shown, since the point is to spot a typo in it.
  await giveRegistrationEmail(page, mistyped);
  const mistypedCode = await waitForRegistrationCode(gamma.url, mistyped);

  // The rest of the account isn't asked for until the email is confirmed.
  await page.goto(link);
  await expect(page).toHaveURL(/\/register\/confirm-email$/);

  await page.getByRole("link", { name: "Use a different email" }).click();
  await expect(
    page.getByLabel("Non student email", { exact: true }),
  ).toHaveValue(mistyped);
  const codesBefore = await registrationCodeCount(gamma.url, email);
  await giveRegistrationEmail(page, email);

  // The code mailed to the mistyped email no longer works.
  const code = await waitForRegistrationCode(gamma.url, email, codesBefore);
  await expectCodeRejected(page, mistypedCode, code);
  await confirmRegistrationEmail(page, gamma.url, email, codesBefore);
  await expect(page.getByText(email, { exact: true })).toBeVisible();

  await page.getByLabel("Nick", { exact: true }).fill(nick);
  await page.getByLabel("First name", { exact: true }).fill("Register");
  await page.getByLabel("Last name", { exact: true }).fill("Tester");
  await page.getByRole("radio", { name: /With a password/ }).check();
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page
    .getByLabel("Don't ask for an email code on this browser for 30 days", {
      exact: true,
    })
    .check();
  await page.getByLabel("I accept the user agreement", { exact: true }).check();
  await Promise.all([
    page.waitForURL("**/login?account-created", { timeout: 15000 }),
    page.getByRole("button", { name: "Create account" }).click(),
  ]);

  // Confirming the email at registration remembers this browser when asked to.
  const signInCodesBefore = await signInCodeCount(gamma.url, email);
  await page.getByLabel("Cid or email", { exact: true }).fill(cid);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Login", exact: true }).click();
  await expect(page.getByText(`Hey, ${nick}!`)).toBeVisible();
  expect(await signInCodeCount(gamma.url, email)).toBe(signInCodesBefore);
});

test("cancelling a registration deletes the email and ends the link", async ({
  page,
  gamma,
  env,
}) => {
  const { link } = await openRegistrationLink(page, gamma, env.gotify);
  const email = uniqueEmail("cancelled");

  await giveRegistrationEmail(page, email);
  await confirmRegistrationEmail(page, gamma.url, email);

  await page.getByRole("button", { name: "Cancel registration" }).click();
  await expect(page).toHaveURL(/\/activate-cid\?cancelled/);
  await expect(
    page.getByText("Your registration was cancelled."),
  ).toBeVisible();

  // Nothing that was entered can be seen again in this browser, and the link no longer works.
  await page.goto(`${gamma.url}/register/confirm-email`);
  await expect(page).toHaveURL(/\/activate-cid$/);
  await page.goto(link);
  await expect(page.getByRole("heading", { name: "Bad token" })).toBeVisible();
  await expect(page.getByText(email)).toHaveCount(0);
});
