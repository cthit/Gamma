import AxeBuilder from "@axe-core/playwright";
import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

const wcagTags = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

const jhalpertUserId = "bc605869-9a4d-46ec-8a29-d00819d4c195";
const digitGroupId = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const digitSuperGroupId = "aed27030-ad90-4526-855c-1e909b1dcecb";
const missingId = "00000000-0000-0000-0000-000000000000";

const signedInPages = [
  { name: "home", path: "/" },
  { name: "users", path: "/users" },
  { name: "user details", path: `/users/${jhalpertUserId}` },
  { name: "groups", path: "/groups" },
  { name: "alumni links", path: "/groups/alumni-links" },
  { name: "group details", path: `/groups/${digitGroupId}` },
  { name: "super group yearbook", path: `/super-groups/${digitSuperGroupId}` },
  { name: "posts", path: "/posts" },
  { name: "my clients", path: "/my-clients" },
  { name: "create official client", path: "/clients/create" },
  { name: "api keys", path: "/api-keys" },
  { name: "admins", path: "/admins" },
  { name: "gdpr", path: "/gdpr" },
  { name: "allow list", path: "/allow-list" },
  { name: "data deletion", path: "/data-deletion" },
  { name: "delete your account", path: "/delete-your-account" },
  { name: "group not found", path: `/groups/${missingId}` },
];

const darkModePages = [
  "home",
  "users",
  "user details",
  "groups",
  "group details",
  "super group yearbook",
  "alumni links",
  "create official client",
];

async function expectNoViolations(page: Page, pageName: string) {
  await page.evaluate(async () => {
    await document.fonts.ready;
    await Promise.allSettled(
      document
        .getAnimations()
        .filter(
          (animation) => animation.effect?.getTiming().iterations !== Infinity,
        )
        .map((animation) => animation.finished),
    );
  });
  const results = await new AxeBuilder({ page }).withTags(wcagTags).analyze();
  const report = results.violations
    .map((violation) =>
      [
        `${violation.id} (${violation.impact ?? "unknown impact"}): ${violation.help}`,
        `  ${violation.helpUrl}`,
        ...violation.nodes.map(
          (node) =>
            `  - ${node.target.join(" ")}\n    ${node.failureSummary?.replaceAll("\n", "\n    ") ?? ""}`,
        ),
      ].join("\n"),
    )
    .join("\n\n");
  expect
    .soft(
      results.violations.map((violation) => violation.id),
      `Accessibility violations on ${pageName} (${page.url()}):\n\n${report}`,
    )
    .toEqual([]);
}

test("authenticator setup is accessible on a narrow phone, including both reveal controls", async ({
  page,
  gamma,
}) => {
  await page.setViewportSize({ width: 320, height: 680 });
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(gamma.url + "/me/security");
  await page
    .getByRole("button", { name: "Set up an authenticator app" })
    .click();
  for (const colorScheme of ["light", "dark"] as const) {
    await page.emulateMedia({ colorScheme });
    await expectNoViolations(page, "Authenticator setup " + colorScheme);
    for (const name of ["QR code", "authenticator app key"]) {
      const show = page.getByRole("button", {
        name: "Show " + name,
        exact: true,
      });
      await show.click();
      const panel = page.getByRole("dialog", { name, exact: true });
      await expect(panel).toBeVisible();
      await expectNoViolations(page, name + " " + colorScheme);
      await expect(panel).toBeInViewport({ ratio: 1 });
      await page.keyboard.press("Escape");
      await expect(show).toBeFocused();
      await expect(panel).toHaveCount(0);
    }
  }
});

test("given the pages of gamma when scanned with axe then they have no WCAG 2.2 AA violations", async ({
  page,
  gamma,
}) => {
  test.setTimeout(300000);

  await page.goto(`${gamma.url}/login`, { timeout: 60000 });
  await expect(page.getByRole("heading", { name: "Gamma" })).toBeVisible({
    timeout: 60000,
  });
  await expectNoViolations(page, "login");

  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  for (const { name, path } of signedInPages) {
    await test.step(name, async () => {
      await page.goto(`${gamma.url}${path}`, { timeout: 30000 });
      await expect(page.getByRole("main")).toBeVisible();
      await expectNoViolations(page, name);
    });
  }
});

test("given dark mode when the pages of gamma are scanned with axe then they have no WCAG 2.2 AA violations", async ({
  page,
  gamma,
}) => {
  test.setTimeout(180000);
  await page.emulateMedia({ colorScheme: "dark" });

  await page.goto(`${gamma.url}/login`, { timeout: 60000 });
  await expect(page.getByRole("heading", { name: "Gamma" })).toBeVisible({
    timeout: 60000,
  });
  await expectNoViolations(page, "login (dark)");

  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  for (const { name, path } of signedInPages.filter((signedInPage) =>
    darkModePages.includes(signedInPage.name),
  )) {
    await test.step(`${name} (dark)`, async () => {
      await page.goto(`${gamma.url}${path}`, { timeout: 30000 });
      await expect(page.getByRole("main")).toBeVisible();
      await expectNoViolations(page, `${name} (dark)`);
    });
  }
});
