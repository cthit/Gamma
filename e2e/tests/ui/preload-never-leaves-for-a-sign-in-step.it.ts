import type { Browser, Locator, Page, Request } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { saveRecoveryKey } from "../../helpers/recovery-key";
import { currentTimeStep, totpCode } from "../../helpers/totp";

// Links preload their page when the pointer rests on them. Hovering must never do what only a
// click may do: a preload that needs a sign-in step must not send the browser to that step, nor
// make Gamma remember a page to return to after one.

async function turnOnTotpInAnotherSession(browser: Browser, baseUrl: string) {
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const page = await context.newPage();
    await login(page, baseUrl, "jhalpert", "password1337", "Big Tuna");
    await page.goto(`${baseUrl}/me/security`);
    await page
      .getByRole("button", { name: "Set up an authenticator app" })
      .click();
    const secret = (
      await page
        .getByLabel("Key to enter in the app", { exact: true })
        .innerText()
    ).replace(/\s/g, "");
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
  // The code used to turn the app on can't be used again.
  await page
    .getByLabel("Six digit code", { exact: true })
    .fill(totpCode(secret, currentTimeStep() + 1));
  await page.getByRole("button", { name: "Continue", exact: true }).click();
}

/** Hovers `link`, whose page needs a sign-in step, and checks that the page stays. */
async function expectHoverToStay(page: Page, link: Locator) {
  const navigations: string[] = [];
  const onRequest = (request: Request) => {
    if (request.isNavigationRequest()) navigations.push(request.url());
  };
  page.on("request", onRequest);
  try {
    // The preload's first call of the page's own data.
    const [preload] = await Promise.all([
      page.waitForEvent("requestfinished", (request) => {
        const path = new URL(request.url()).pathname;
        return path.startsWith("/rpc/") && !path.includes(".SessionService/");
      }),
      link.hover(),
    ]);
    expect((await preload.response())?.status()).toBe(401);
    // Nor does it tell Gamma a page to return to.
    expect(await preload.headerValue("X-Gamma-Page")).toBeNull();
    // The page has handled the answer once it runs the next task.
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

  // A link is preloaded on hover: its page loads its data.
  await Promise.all([
    page.waitForRequest((request) =>
      new URL(request.url()).pathname.endsWith(
        ".GroupsService/GetGroupsOverview",
      ),
    ),
    nav.getByRole("link", { name: "Groups", exact: true }).hover(),
  ]);

  // Signing in now needs the authenticator code as well, so every page asks for it.
  const secret = await turnOnTotpInAnotherSession(browser, gamma.url);
  // A link of the navigation, and a link in the page: a group you are a member of.
  await expectHoverToStay(
    page,
    nav.getByRole("link", { name: "Your clients" }),
  );
  await expectHoverToStay(
    page,
    page.getByRole("main").getByRole("link", { name: "P.R.I.T. 26" }),
  );

  // Clicking a link does go to the step, and returns to its page afterwards.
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
  // Another tab of the same session, still showing the start page.
  const other = await page.context().newPage();
  await other.goto(gamma.url);
  await expect(other.getByText("Hey, Big Tuna!")).toBeVisible();

  const secret = await turnOnTotpInAnotherSession(browser, gamma.url);
  // Opening a page goes to the step, and Gamma remembers the page.
  await page
    .getByRole("navigation", { name: "Main" })
    .getByRole("link", { name: "Your clients" })
    .click();
  await expect(page).toHaveURL(/\/login\/totp$/);

  // Meanwhile a link is hovered in the other tab: its preload needs the step too.
  await expectHoverToStay(
    other,
    other
      .getByRole("navigation", { name: "Main" })
      .getByRole("link", { name: "Groups", exact: true }),
  );

  // The step still returns to the page that was opened, not to the other tab's page.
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

  // Hold the preload's call until the link has been clicked, so the click finds it in flight.
  let release: () => void = () => undefined;
  const clicked = new Promise<void>((resolve) => {
    release = resolve;
  });
  let holding: () => void = () => undefined;
  const held = new Promise<void>((resolve) => {
    holding = resolve;
  });
  let first = true;
  await page.route(
    (url) => url.pathname.endsWith(".ClientsService/ListMyClients"),
    async (route) => {
      // Only the preload's call: it tells Gamma no page to return to.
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

  // The page's own calls, once it is loaded for real, go to the step and return to it.
  await enterTotp(page, secret);
  await expect(page).toHaveURL((url) => url.pathname === "/my-clients");
  await expect(
    page.getByRole("heading", { name: "Your clients" }),
  ).toBeVisible();
});
