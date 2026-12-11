import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import { clickWithTheMouse, holdCalls } from "../../helpers/hold-calls";
import {
  confirmRegistrationEmail,
  giveRegistrationEmail,
  openRegistrationLink,
} from "../../helpers/registration";
import { uniqueCid, uniqueEmail } from "../../helpers/strings";

// The last step of a registration is one busy scope: while its account is being created, its
// Cancel registration, in the footer, is disabled. Cancelling then would end the registration and
// use up its link while the account is made from it.

test("a registration can't be cancelled while its account is being created", async ({
  page,
  gamma,
  env,
}) => {
  await openRegistrationLink(page, gamma, env.gotify);
  const email = uniqueEmail("busy");
  const password = `${uniqueCid("register")}pw`;
  await giveRegistrationEmail(page, email);
  await confirmRegistrationEmail(page, gamma.url, email);

  await page.getByLabel("Nick", { exact: true }).fill(uniqueCid("nick"));
  await page.getByLabel("First name", { exact: true }).fill("Register");
  await page.getByLabel("Last name", { exact: true }).fill("Tester");
  await page.getByRole("radio", { name: /With a password/ }).check();
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page.getByLabel("I accept the user agreement", { exact: true }).check();

  const url = page.url();
  const release = await holdCalls(page, "RegistrationService/CreateAccount");
  await page.getByRole("button", { name: "Create account" }).click();
  const cancel = page.getByRole("button", { name: "Cancel registration" });
  await expect(cancel).toBeDisabled();
  // A click on it does nothing meanwhile.
  await clickWithTheMouse(page, cancel);
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  expect(page.url()).toBe(url);

  release();
  await page.waitForURL("**/login?account-created", { timeout: 15000 });
});
