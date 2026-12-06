import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import {
  signInCodeCount,
  waitForMailLink,
  waitForRegistrationCode,
} from "../../helpers/mail";
import { login, logout } from "../../helpers/auth";
import { uniqueCid, uniqueEmail } from "../../helpers/strings";
import { rowWithText } from "../../helpers/a11y";

test("a mistyped email can be changed before the account is created", async ({
  page,
  gamma,
  env,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );
  const cid = uniqueCid("reg").slice(0, 10);
  await page.goto(`${gamma.url}/allow-list`, { timeout: 30000 });
  await page.getByLabel("Cid", { exact: true }).fill(cid);
  await Promise.all([
    expect(rowWithText(page, cid)).toBeVisible({ timeout: 15000 }),
    page.getByRole("button", { name: "Active", exact: true }).click(),
  ]);
  await logout(page);

  await page.goto(`${gamma.url}/activate-cid`, { timeout: 30000 });
  await page.getByLabel("Cid", { exact: true }).fill(cid);
  await Promise.all([
    page.waitForURL("**/email-sent", { timeout: 20000 }),
    page.getByRole("button", { name: "Activate cid" }).click(),
  ]);
  await page.goto(
    await waitForMailLink(
      env.gotify,
      gamma.url,
      `${cid}@chalmers.se`,
      "/register",
    ),
  );

  const nick = uniqueCid("nick");
  const password = `${uniqueCid("register")}pw`;
  const email = uniqueEmail("newuser");
  const mistyped = email.replace("@", "@typo-");

  await page.getByLabel("Non student email", { exact: true }).fill(mistyped);
  await page.getByLabel("Nick", { exact: true }).fill(nick);
  await page.getByLabel("First name", { exact: true }).fill("Register");
  await page.getByLabel("Last name", { exact: true }).fill("Tester");
  await page.getByRole("radio", { name: /With a password/ }).check();
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page.getByLabel("I accept the user agreement", { exact: true }).check();
  await Promise.all([
    page.waitForURL("**/register/confirm-email", { timeout: 15000 }),
    page.getByRole("button", { name: "Create account" }).click(),
  ]);

  // The whole email is shown, since the point is to spot a typo in it.
  await expect(page.getByText(mistyped)).toBeVisible();
  const mistypedCode = await waitForRegistrationCode(gamma.url, mistyped);

  // Nothing is created until the code is given.
  await page.goto(`${gamma.url}/login`);
  await page.getByLabel("Cid or email", { exact: true }).fill(cid);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Login", exact: true }).click();
  await expect(page).toHaveURL(/\/login\?error/);

  await page.goto(`${gamma.url}/register/confirm-email`);
  await page.getByRole("link", { name: "Go back and change it" }).click();
  await expect(page.getByText("Finish setting up your account")).toBeVisible();
  await expect(page.getByLabel("Nick", { exact: true })).toHaveValue(nick);
  await expect(
    page.getByRole("radio", { name: /With a password/ }),
  ).toBeChecked();
  await page.getByLabel("Non student email", { exact: true }).fill(email);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page.getByLabel("I accept the user agreement", { exact: true }).check();
  await Promise.all([
    page.waitForURL("**/register/confirm-email", { timeout: 15000 }),
    page.getByRole("button", { name: "Create account" }).click(),
  ]);
  await expect(page.getByText(email, { exact: true })).toBeVisible();
  const code = await waitForRegistrationCode(gamma.url, email);

  // The code mailed to the mistyped email no longer works.
  if (mistypedCode !== code) {
    await page.getByLabel("Six digit code", { exact: true }).fill(mistypedCode);
    await page.getByRole("button", { name: "Create account" }).click();
    await expect(page.getByText("That code wasn't right.")).toBeVisible();
  }

  await page.getByLabel("Six digit code", { exact: true }).fill(code);
  await page
    .getByLabel("Don't ask for an email code on this browser for 30 days", {
      exact: true,
    })
    .check();
  await Promise.all([
    page.waitForURL("**/login?account-created", { timeout: 15000 }),
    page.getByRole("button", { name: "Create account" }).click(),
  ]);

  // Confirming the email at registration remembers this browser when asked to.
  const codesBefore = await signInCodeCount(gamma.url, email);
  await page.getByLabel("Cid or email", { exact: true }).fill(cid);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Login", exact: true }).click();
  await expect(page.getByText(`Hey, ${nick}!`)).toBeVisible();
  expect(await signInCodeCount(gamma.url, email)).toBe(codesBefore);
});
