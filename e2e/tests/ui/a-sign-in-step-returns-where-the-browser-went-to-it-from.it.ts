import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { signInWithPassword } from "../../helpers/auth";
import { holdCalls } from "../../helpers/hold-calls";
import { finishAdminSignIn } from "../../helpers/passkeys";

// Gamma answers a call that needs a sign-in step with the step's location, and returns to the page
// the call was made from once the step is done: only should the browser go to the step from that
// answer, though. A user who has gone elsewhere meanwhile doesn't, and the answer changes nothing:
// a step they went to from elsewhere, such as a page that needs it, returns to that page.

test("a save that needs a step once the user has gone elsewhere doesn't change where the step they went to returns to", async ({
  page,
  gamma,
  env,
}) => {
  await page.goto(`${gamma.url}/login`);
  await signInWithPassword(page, gamma.url, "jhalpert", "password1337");
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();

  // Jim saves his information, and Gamma gets the save only later.
  const release = await holdCalls(page, "MeService/UpdateMe");
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await expect(page.getByText("Editing your information")).toBeVisible();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("button", { name: "Save" })).toBeDisabled();
  // He goes on to his clients.
  await page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients" })
    .click();
  await page.waitForURL((url) => url.pathname === "/my-clients");
  await expect(
    page.getByRole("heading", { name: "Your clients" }),
  ).toBeVisible();

  // He is made an admin meanwhile, who signs in with a passkey: Admins, which he opens in another
  // tab, sends him to the step that adds one.
  const result = await env.postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-c",
    "INSERT INTO g_admin_user(user_id,created_at) SELECT user_id,NOW() FROM g_user WHERE cid='jhalpert'",
  ]);
  expect(result.exitCode).toBe(0);
  const admins = await page.context().newPage();
  await admins.goto(`${gamma.url}/admins`);
  await admins.waitForURL((url) => url.pathname === "/login/confirm");

  // Only now does Gamma get the save, which needs the step as well. Its page has been left, so the
  // browser doesn't go to the step from its answer.
  const answered = page.waitForResponse((response) =>
    response.url().endsWith("/rpc/gamma.web.v1.MeService/UpdateMe"),
  );
  release();
  expect((await answered).status()).toBe(401);
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  expect(new URL(page.url()).pathname).toBe("/my-clients");
  await page.close();

  // The step returns to Admins, where he went to it from.
  await finishAdminSignIn(admins);
  await admins.waitForURL((url) => url.pathname === "/admins");
  await expect(admins.getByRole("table", { name: "Admins" })).toBeVisible();
});
