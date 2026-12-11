import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

// A refused save of a group's edit form shows what was wrong where it was wrong: an error of a
// member's row stays with that member's row, also once a row above it is removed. And the focus
// goes to the first field the form shows as invalid, or else back to Save, never to the page.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";

async function openEditForm(page: Page) {
  await articleByHeading(page, "Group details")
    .getByRole("button", { name: "Edit", exact: true })
    .click();
  return articleByHeading(page, "Edit group details");
}

test("an error of a member's row stays with its member when a row above is removed, and gets the focus", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const form = await openEditForm(page);
  const names = form.getByLabel("Unofficial post name", { exact: true });
  await expect(names).toHaveCount(3);
  const before = await names.evaluateAll((fields) =>
    fields.map((field) => (field as unknown as { value: string }).value),
  );

  // The second member's name is too long.
  await names.nth(1).fill("x".repeat(51));
  const [refused] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateGroup"),
    ),
    form.getByRole("button", { name: "Save", exact: true }).click(),
  ]);
  expect(refused.ok()).toBe(false);
  await expect(names.nth(1)).toHaveAttribute("aria-invalid", "true");
  await expect(names.nth(1)).toBeFocused();

  // The first member's row is removed: the error stays with the second member.
  await form
    .getByRole("button", { name: /^Delete / })
    .first()
    .click();
  await expect(names).toHaveCount(2);
  await expect(names.nth(0)).toHaveValue("x".repeat(51));
  await expect(names.nth(0)).toHaveAttribute("aria-invalid", "true");
  await expect(names.nth(1)).toHaveValue(before[2] ?? "");
  await expect(names.nth(1)).not.toHaveAttribute("aria-invalid", "true");
});

test("after a save refused for another reason, the focus goes back to Save", async ({
  page,
  env,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const form = await openEditForm(page);
  await form
    .getByLabel("Pretty name", { exact: true })
    .fill("digIT 25 renamed");
  // Someone else changes the group meanwhile.
  await sql(
    env.postgres,
    `UPDATE g_group SET version = version + 1 WHERE group_id = '${DIGIT_2025_ID}'`,
  );

  const save = form.getByRole("button", { name: "Save", exact: true });
  const [refused] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateGroup"),
    ),
    save.click(),
  ]);
  expect(refused.ok()).toBe(false);
  await expect(save).toBeEnabled();
  await expect(save).toBeFocused();
});

async function sql(
  postgres: StartedPostgreSqlContainer,
  query: string,
): Promise<void> {
  const result = await postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-tAc",
    query,
  ]);
  if (result.exitCode !== 0) {
    throw new Error(`psql failed: ${result.stderr}`);
  }
}
