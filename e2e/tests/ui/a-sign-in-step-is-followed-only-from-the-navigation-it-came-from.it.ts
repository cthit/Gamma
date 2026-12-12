import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { signal, holdCalls } from "../../helpers/hold-calls";
import { addPasskey } from "../../helpers/passkeys";
import { csrfToken, redirectAnswer } from "../../helpers/rpc";

async function settle(page: Page): Promise<void> {
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
}

test("a save answered with a sign-in step after the admin went elsewhere and back leaves them where they are", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/users`);
  await personWithText(page, "jhalpert").getByRole("link").first().click();
  await expect(
    page.getByRole("heading", { level: 2, name: "Big Tuna", exact: true }),
  ).toBeVisible();
  const editPage = `${new URL(page.url()).pathname}/edit`;
  await page.goto(`${gamma.url}${editPage}`);
  await expect(page.getByLabel("Nick", { exact: true })).toBeVisible();

  const { promise: released, resolve: release } = signal();
  await page.route(
    "**/rpc/gamma.web.v1.PeopleService/UpdateUser",
    async (route) => {
      await released;
      await route.fulfill({
        status: 401,
        contentType: "application/json",
        body: redirectAnswer("/login/confirm"),
      });
    },
  );
  await page.getByRole("button", { name: "Save" }).click();
  await page.getByRole("link", { name: "People", exact: true }).first().click();
  await page.waitForURL((url) => url.pathname === "/users");
  await expect(
    page.getByRole("heading", { level: 2, name: "People", exact: true }),
  ).toBeVisible();
  await page.goBack();
  await page.waitForURL((url) => url.pathname === editPage);
  await expect(page.getByLabel("Nick", { exact: true })).toBeVisible();

  const answered = page.waitForResponse((response) =>
    response.url().endsWith("/rpc/gamma.web.v1.PeopleService/UpdateUser"),
  );
  release();
  await answered;
  await settle(page);
  expect(new URL(page.url()).pathname).toBe(editPage);
  await expect(page.getByLabel("Nick", { exact: true })).toBeVisible();
  await expect(page.getByRole("alert")).toHaveCount(0);
});

test("removing the password sends the user to sign in again also once they have gone elsewhere", async ({
  page,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "kmalone", "password1337");
  await page.goto(`${gamma.url}/me/security`);
  await addPasskey(page, "Laptop");
  await expect(
    page.getByText("The passkey was added. You sign in with passkeys only."),
  ).toBeVisible();
  const result = await env.postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-c",
    "UPDATE g_user SET password = (SELECT password FROM g_user WHERE cid = 'pbeesly') WHERE cid = 'kmalone'",
  ]);
  expect(result.exitCode).toBe(0);
  await page.reload();

  const release = await holdCalls(page, "SignInMethodsService/RemovePassword");
  await page.getByRole("button", { name: "Remove password" }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: "Remove password" })
    .click();
  await page.getByRole("link", { name: "Home", exact: true }).first().click();
  await page.waitForURL((url) => url.pathname === "/");

  release();
  await page.waitForURL(
    (url) => url.pathname === "/login" && url.search === "?security-changed",
  );
});

test("a page that shares the call of an earlier navigation goes to sign in when the session is gone", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const release = await holdCalls(page, "ClientsService/ListMyClients");

  const yourClients = page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients" });
  const called = page.waitForRequest((request) =>
    request.url().endsWith("/rpc/gamma.web.v1.ClientsService/ListMyClients"),
  );
  await yourClients.dispatchEvent("click");
  await page.waitForURL((url) => url.pathname === "/my-clients");
  await called;
  await page.goBack();
  await page.waitForURL((url) => url.pathname === "/");
  await yourClients.dispatchEvent("click");
  await page.waitForURL((url) => url.pathname === "/my-clients");

  const token = await csrfToken(page.request, gamma.url);
  const signedOut = await page.request.post(`${gamma.url}/logout`, {
    form: { _csrf: token },
    maxRedirects: 0,
  });
  expect(signedOut.status()).toBe(302);
  release();

  await page.waitForURL((url) => url.pathname === "/login");
  await expect(page.getByLabel("Cid or email", { exact: true })).toBeVisible();
});
