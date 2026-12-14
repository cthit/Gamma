import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { signInWithPassword } from "../../helpers/auth";
import { holdCalls } from "../../helpers/hold-calls";
import { finishAdminSignIn } from "../../helpers/passkeys";

test("a save that needs a step once the user has gone elsewhere doesn't change where the step they went to returns to", async ({
  page,
  gamma,
  env,
}) => {
  await page.goto(`${gamma.url}/login`);
  await signInWithPassword(page, gamma.url, "jhalpert", "password1337");
  await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();

  const release = await holdCalls(page, "MeService/UpdateMe");
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await expect(page.getByText("Editing your information")).toBeVisible();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("button", { name: "Save" })).toBeDisabled();
  await page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients" })
    .click();
  await page.waitForURL((url) => url.pathname === "/my-clients");
  await expect(
    page.getByRole("heading", { name: "Your clients" }),
  ).toBeVisible();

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

  await finishAdminSignIn(admins);
  await admins.waitForURL((url) => url.pathname === "/admins");
  await expect(admins.getByRole("table", { name: "Admins" })).toBeVisible();
});
