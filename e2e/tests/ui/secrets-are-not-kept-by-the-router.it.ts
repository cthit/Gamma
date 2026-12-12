import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { waitForMailLink } from "../../helpers/mail";
import {
  heldRouterStrings,
  holdRouter,
  routerMatchStrings,
} from "../../helpers/query-cache";
import { leaveDocument } from "../../helpers/document-left";
import {
  giveRegistrationEmail,
  openRegistrationLink,
} from "../../helpers/registration";
import { uniqueCid } from "../../helpers/strings";
import { defined } from "../../helpers/defined";
import { articleByHeading } from "../../helpers/a11y";

// TanStack Router keeps what the loader of a page returned: once the page is left, for minutes, and
// for the page shown, as long as the document lives, also once it is left for another one. So a
// page whose loader loads a secret, such as the token of the link that confirms a new email, or the
// registration link that the code page offers to change the email with, returns none of it from its
// loader: the page reads it from TanStack Query, which forgets it, and from its url.

test("the token of an email change is not kept by the router once its page is left", async ({
  page,
  env,
  gamma,
}) => {
  const newEmail = "dwight.k.schrute@example.org";
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  await page.getByRole("button", { name: "Change email" }).click();
  await page.getByLabel("New email", { exact: true }).fill(newEmail);
  await page
    .getByLabel("Current password", { exact: true })
    .fill("password1337");
  await page.getByRole("button", { name: "Send confirmation link" }).click();
  await expect(
    page.getByText("We sent a confirmation link to your new email."),
  ).toBeVisible({ timeout: 10000 });
  const link = await waitForMailLink(
    env.gotify,
    gamma.url,
    newEmail,
    "/me/confirm-email",
  );
  const token = defined(
    new URL(link).searchParams.get("token"),
    "the token of the link",
  );

  await page.goto(link);
  await expect(page.getByText("Confirm your new email")).toBeVisible({
    timeout: 10000,
  });
  // Not even the page shown has it from its loader: only its url has it.
  expect(
    (await routerMatchStrings(page)).filter((string) => string.includes(token)),
  ).toEqual([]);

  // Left within the app, for another page.
  await page.getByRole("link", { name: "Cancel", exact: true }).click();
  await page.waitForURL((url) => url.pathname === "/");
  await expect(articleByHeading(page, "Your information")).toBeVisible();
  await expect(page.getByText("Confirm your new email")).toHaveCount(0);
  expect(
    (await routerMatchStrings(page)).filter((string) => string.includes(token)),
  ).toEqual([]);
});

test("the registration link is nowhere in the router once the document of its code page is left", async ({
  page,
  env,
  gamma,
}) => {
  const { link } = await openRegistrationLink(page, gamma, env.gotify);
  const token = defined(
    new URL(link).searchParams.get("token"),
    "the token of the registration link",
  );
  // The code page offers to change the email with the registration link, which Gamma gives it.
  await giveRegistrationEmail(page, `${uniqueCid("left")}@example.org`);
  const changeEmail = await page
    .getByRole("link", { name: "Use a different email" })
    .getAttribute("href");
  expect(
    new URL(defined(changeEmail, "the link"), gamma.url).searchParams.get(
      "token",
    ),
  ).toBe(token);
  expect(new URL(page.url()).search).toBe("");

  await holdRouter(page);
  await leaveDocument(page);
  expect(
    (await heldRouterStrings(page)).filter((string) => string.includes(token)),
  ).toEqual([]);
});

test("the token of an email change is nowhere in the router but its url once the document is left", async ({
  page,
  env,
  gamma,
}) => {
  const newEmail = "pam.beesly.left@example.org";
  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await page.getByRole("button", { name: "Change email" }).click();
  await page.getByLabel("New email", { exact: true }).fill(newEmail);
  await page
    .getByLabel("Current password", { exact: true })
    .fill("password1337");
  await page.getByRole("button", { name: "Send confirmation link" }).click();
  await expect(
    page.getByText("We sent a confirmation link to your new email."),
  ).toBeVisible({ timeout: 10000 });
  const link = await waitForMailLink(
    env.gotify,
    gamma.url,
    newEmail,
    "/me/confirm-email",
  );
  const token = defined(
    new URL(link).searchParams.get("token"),
    "the token of the link",
  );
  await page.goto(link);
  await expect(page.getByText("Confirm your new email")).toBeVisible({
    timeout: 10000,
  });

  await holdRouter(page);
  await leaveDocument(page);
  expect(
    (await heldRouterStrings(page)).filter((string) => string.includes(token)),
  ).toEqual([]);
});
