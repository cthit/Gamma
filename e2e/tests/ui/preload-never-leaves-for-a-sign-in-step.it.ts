import { revealSecret } from "../../helpers/private-fields";
import { signal } from "../../helpers/hold-calls";
import type { Browser, Locator, Page, Request } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { saveRecoveryKey } from "../../helpers/recovery-key";
import { currentTimeStep, totpCode } from "../../helpers/totp";

async function turnOnTotpInAnotherSession(browser: Browser, baseUrl: string) {
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const page = await context.newPage();
    await login(page, baseUrl, "jhalpert", "password1337", "Big Tuna");
    await page.goto(`${baseUrl}/me/security`);
    await page
      .getByRole("button", { name: "Set up an authenticator app" })
      .click();
    const secret = (await revealSecret(page, "authenticator app key")).replace(
      /\s/g,
      "",
    );
    await page
      .getByLabel("Code from the app", { exact: true })
      .fill(totpCode(secret, currentTimeStep()));
    await page.getByRole("button", { name: "Turn on", exact: true }).click();
    await saveRecoveryKey(page);
    await expect(
      page.getByText("Your authenticator app is set up."),
    ).toBeVisible();
    return secret;
  } finally {
    await context.close();
  }
}

async function enterTotp(page: Page, secret: string) {
  await expect(page).toHaveURL(/\/login\/totp$/);
  await page
    .getByLabel("Six digit code", { exact: true })
    .fill(totpCode(secret, currentTimeStep() + 1));
  await page.getByRole("button", { name: "Continue", exact: true }).click();
}

async function expectHoverToStay(page: Page, link: Locator) {
  const navigations: string[] = [];
  const onRequest = (request: Request) => {
    if (request.isNavigationRequest()) navigations.push(request.url());
  };
  page.on("request", onRequest);
  try {
    const [preload] = await Promise.all([
      page.waitForEvent("requestfinished", (request) => {
        const path = new URL(request.url()).pathname;
        return path.startsWith("/rpc/") && !path.includes(".SessionService/");
      }),
      link.hover(),
    ]);
    expect((await preload.response())?.status()).toBe(401);
    expect(await preload.headerValue("X-Gamma-Page")).toBeNull();
    await page.evaluate(
      () => new Promise((resolve) => requestAnimationFrame(resolve)),
    );
    expect(navigations).toEqual([]);
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
  } finally {
    page.off("request", onRequest);
  }
}

test("hovering a link preloads its page, but never leaves for a sign-in step", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const nav = page.getByRole("navigation", { name: "Main" });

  await Promise.all([
    page.waitForRequest((request) =>
      new URL(request.url()).pathname.endsWith(
        ".GroupsService/GetGroupsOverview",
      ),
    ),
    nav.getByRole("link", { name: "Groups", exact: true }).hover(),
  ]);

  const secret = await turnOnTotpInAnotherSession(browser, gamma.url);
  await expectHoverToStay(
    page,
    nav.getByRole("link", { name: "Your clients" }),
  );
  await expectHoverToStay(
    page,
    page.getByRole("main").getByRole("link", { name: "P.R.I.T. 26" }),
  );

  await nav.getByRole("link", { name: "Your clients" }).click();
  await enterTotp(page, secret);
  await expect(page).toHaveURL((url) => url.pathname === "/my-clients");
  await expect(
    page.getByRole("heading", { name: "Your clients" }),
  ).toBeVisible();
});

test("hovering a link doesn't change the page returned to after a sign-in step", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const other = await page.context().newPage();
  await other.goto(gamma.url);
  await expect(other.getByText("Hey, Big Tuna!")).toBeVisible();

  const secret = await turnOnTotpInAnotherSession(browser, gamma.url);
  await page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients" })
    .click();
  await expect(page).toHaveURL(/\/login\/totp$/);

  await expectHoverToStay(
    other,
    other
      .getByRole("navigation", { name: "Main" })
      .getByRole("link", { name: "Groups", exact: true }),
  );

  await enterTotp(page, secret);
  await expect(page).toHaveURL((url) => url.pathname === "/my-clients");
  await expect(
    page.getByRole("heading", { name: "Your clients" }),
  ).toBeVisible();
});

test("a link clicked while its preload waits goes to the sign-in step, and back to its page", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const secret = await turnOnTotpInAnotherSession(browser, gamma.url);
  const link = page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients" });

  const { promise: clicked, resolve: release } = signal();
  const { promise: held, resolve: holding } = signal();
  let first = true;
  await page.route(
    (url) => url.pathname.endsWith(".ClientsService/ListMyClients"),
    async (route) => {
      const isFirst = first;
      first = false;
      const preload =
        isFirst && (await route.request().headerValue("X-Gamma-Page")) === null;
      if (preload) {
        holding();
        await clicked;
      }
      await route.continue();
    },
  );
  await Promise.all([held, link.hover()]);
  await link.click();
  release();

  await enterTotp(page, secret);
  await expect(page).toHaveURL((url) => url.pathname === "/my-clients");
  await expect(
    page.getByRole("heading", { name: "Your clients" }),
  ).toBeVisible();
});
