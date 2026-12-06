import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueCid, uniqueEmail } from "../../helpers/strings";
import {
  confirmRegistrationEmail,
  giveRegistrationEmail,
  openRegistrationLink,
} from "../../helpers/registration";

test("given an allowed cid when completing registration then the new user can sign in", async ({
  page,
  gamma,
  env,
}) => {
  const { cid } = await openRegistrationLink(page, gamma, env.gotify);

  const password = `${uniqueCid("register")}pw`;
  const nick = uniqueCid("nick");
  const email = uniqueEmail("newuser");

  // The email is confirmed before the rest of the account is asked for.
  await giveRegistrationEmail(page, email);
  await confirmRegistrationEmail(page, gamma.url, email);
  await expect(page.getByText(email, { exact: true })).toBeVisible();

  await page.getByLabel("Nick", { exact: true }).fill(nick);
  await page.getByLabel("First name", { exact: true }).fill("Register");
  await page.getByLabel("Last name", { exact: true }).fill("Tester");
  await page.getByRole("radio", { name: /With a password/ }).check();
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await expect(
    page.getByLabel("Don't ask for an email code on this browser for 30 days", {
      exact: true,
    }),
  ).not.toBeChecked();
  await page
    .getByRole("combobox", {
      name: "Which year did the user start at IT?",
      exact: true,
    })
    .selectOption("2020");
  await page
    .getByRole("combobox", {
      name: "What language does the user prefer?",
      exact: true,
    })
    .selectOption("EN");
  await page.getByLabel("I accept the user agreement", { exact: true }).check();

  await Promise.all([
    page.waitForURL("**/login?account-created", { timeout: 15000 }),
    page.getByRole("button", { name: "Create account" }).click(),
  ]);

  await expect(page.getByText("Your account has been created.")).toBeVisible({
    timeout: 10000,
  });

  await login(page, gamma.url, cid, password, nick);
});
