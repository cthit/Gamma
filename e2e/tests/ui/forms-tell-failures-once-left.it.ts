import type { Page, Route } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

// A save that fails says so wherever the user is when Gamma answers: a failure shown only on a form
// or card that the user has left is shown on nothing, and they would think it worked. That goes
// for the failures a form shows next to its fields too.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";

// A valid 1x1 PNG.
const onePixelPng = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

test("a form whose save fails on a field after the admin left it says why", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/types`);

  const answer = await answerLater(
    page,
    gamma.url,
    "SuperGroupTypesService/CreateSuperGroupType",
  );
  // The type exists already, which Gamma tells about the field.
  const type = page.getByLabel("Type", { exact: true });
  await type.fill("committee");
  await type.press("Enter");
  expect(await answer.read).toBe(false);

  await page.getByRole("link", { name: "Home", exact: true }).click();
  // Home is shown, and the form is gone.
  await expect(type).toHaveCount(0);
  answer.release();

  await expect(
    page.getByRole("alert").filter({ hasText: "Type already exist" }),
  ).toBeVisible();
});

test("an upload of a group image that fails after the user left the page says why", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);

  const answer = await answerLater(
    page,
    gamma.url,
    "GroupsService/SetGroupImage",
  );
  // Not an image, which Gamma finds out from what the file holds.
  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: Buffer.alloc(100),
  });
  await page
    .getByRole("button", { name: "Upload avatar", exact: true })
    .click();
  expect(await answer.read).toBe(false);

  await page.getByRole("link", { name: "Home", exact: true }).click();
  // Home is shown, and the card is gone.
  await expect(
    page.getByRole("button", { name: "Upload avatar", exact: true }),
  ).toHaveCount(0);
  answer.release();

  await expect(
    page.getByRole("alert").filter({ hasText: "Failed to upload avatar." }),
  ).toBeVisible();
});

test("a group image uploaded with a double click is uploaded once", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const uploads: string[] = [];
  page.on("request", (request) => {
    if (request.url().endsWith(".GroupsService/SetGroupImage")) {
      uploads.push(request.url());
    }
  });

  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: onePixelPng,
  });
  const upload = page.getByRole("button", {
    name: "Upload avatar",
    exact: true,
  });
  // Both clicks come before the page has done anything else, while the file is still being read.
  const [uploaded] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/SetGroupImage"),
    ),
    upload.evaluate((button: HTMLButtonElement) => {
      button.click();
      button.click();
    }),
  ]);
  expect(uploaded.ok()).toBe(true);
  await expect(upload).toBeDisabled();
  // The page has had the time to send a second one, had it made it.
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 1000)),
  );
  expect(uploads).toHaveLength(1);
});

test("an account deletion that fails once the user has left it and opened it again says why, once", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/delete-your-account`);

  // Gamma turns the deletion down, late, for a change made meanwhile.
  let release = () => {
    // Replaced below.
  };
  const later = new Promise<void>((resolve) => {
    release = resolve;
  });
  let called = () => {
    // Replaced below.
  };
  const calledGamma = new Promise<void>((resolve) => {
    called = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.AccountDeletionService/DeleteAccount",
    async (route) => {
      called();
      await later;
      await route
        .fulfill({
          status: 409,
          contentType: "application/json",
          body: JSON.stringify({
            code: "aborted",
            message: "Your account was changed meanwhile.",
          }),
        })
        .catch(() => undefined);
    },
    { times: 1 },
  );
  await page
    .getByLabel("Confirm password", { exact: true })
    .fill("password1337");
  await page.getByRole("button", { name: "Delete the account" }).click();
  await calledGamma;

  // The user leaves the form, and opens the page again: a new form, which made no call.
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "Delete the account" }),
  ).toHaveCount(0);
  await page.goBack();
  await expect(
    page.getByRole("button", { name: "Delete the account" }),
  ).toBeEnabled();
  release();

  const told = page
    .getByRole("alert")
    .filter({ hasText: "Your account was changed meanwhile." });
  await expect(told).toBeVisible();
  // The page has had the time to tell it again, had it done so.
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 1000)),
  );
  await expect(told).toHaveCount(1);
  // It offers to load the page again, which is the one the deletion was made from.
  await expect(told.getByRole("button", { name: "Reload" })).toBeVisible();
});

test("a reset of how a user signs in that fails while the admin tries to leave the user says why, once", async ({
  page,
  env,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  const tuna = await env.postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-tAc",
    "SELECT user_id FROM g_user WHERE cid = 'jhalpert'",
  ]);
  await page.goto(`${gamma.url}/users/${tuna.stdout.trim()}`);

  // Gamma turns the reset down, late.
  let release = () => {
    // Replaced below.
  };
  const later = new Promise<void>((resolve) => {
    release = resolve;
  });
  let called = () => {
    // Replaced below.
  };
  const calledGamma = new Promise<void>((resolve) => {
    called = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.PeopleService/ResetSignIn",
    async (route) => {
      called();
      await later;
      await route
        .fulfill({
          status: 400,
          contentType: "application/json",
          body: JSON.stringify({
            code: "failed_precondition",
            message: "The reset was turned down.",
          }),
        })
        .catch(() => undefined);
    },
    { times: 1 },
  );
  page.once("dialog", (dialog) => dialog.accept());
  await articleByHeading(page, "How the user signs in")
    .getByRole("button", { name: "Reset sign-in and generate recovery link" })
    .click();
  await calledGamma;

  // The admin can't leave the user while the reset is under way: the recovery link it makes is
  // shown once, on this page.
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  await expect(articleByHeading(page, "How the user signs in")).toHaveCount(1);
  release();

  const told = page
    .getByRole("alert")
    .filter({ hasText: "The reset was turned down." });
  await expect(told).toBeVisible();
  // The page has had the time to tell it again, had it done so.
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 1000)),
  );
  await expect(told).toHaveCount(1);
  // Once it has failed, the admin can leave.
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(articleByHeading(page, "How the user signs in")).toHaveCount(0);
});

/**
 * Holds Gamma's answer to the next call of `method` until `release` is called. `read` tells, once
 * Gamma has answered, whether it answered with success.
 */
async function answerLater(
  page: Page,
  baseUrl: string,
  method: string,
): Promise<{ read: Promise<boolean>; release: () => void }> {
  let release = () => {
    // Replaced below.
  };
  const later = new Promise<void>((resolve) => {
    release = resolve;
  });
  let read: (ok: boolean) => void = () => {
    // Replaced below.
  };
  const answered = new Promise<boolean>((resolve) => {
    read = resolve;
  });
  await page.route(
    `**/rpc/gamma.web.v1.${method}`,
    async (route: Route) => {
      // Made from here rather than the browser, so it says it comes from Gamma's own pages as the
      // browser would.
      const response = await route.fetch({
        headers: {
          ...route.request().headers(),
          Origin: new URL(baseUrl).origin,
          "Sec-Fetch-Site": "same-origin",
        },
      });
      read(response.ok());
      await later;
      await route.fulfill({ response }).catch(() => undefined);
    },
    { times: 1 },
  );
  return { read: answered, release };
}
