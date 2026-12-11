import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { rpc } from "../../helpers/rpc";

// Members change their group's images. A member that an admin removed from the group may no
// longer, also from the group's page that they opened before: Gamma turns the change down, and
// changes nothing, the group's version included.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";

// A valid 1x1 PNG.
const onePixelPng = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

test("a member that an admin removed from the group can't change its images", async ({
  page,
  browser,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const upload = page.getByRole("button", {
    name: "Upload avatar",
    exact: true,
  });
  await expect(upload).toBeVisible();

  // An admin removes Big Tuna from the group, from the group's edit form.
  const admin = await browser.newPage();
  try {
    const { cid, password } = adminCredentials(gamma);
    await login(admin, gamma.url, cid, password, "admin");
    await admin.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
    await admin
      .getByRole("button", { name: "Edit", exact: true })
      .first()
      .click();
    await admin
      .getByRole("button", { name: "Delete Big Tuna", exact: true })
      .click();
    const [saved] = await Promise.all([
      admin.waitForResponse((response) =>
        response.url().endsWith(".GroupsService/UpdateGroup"),
      ),
      admin.getByRole("button", { name: "Save", exact: true }).click(),
    ]);
    expect(saved.ok()).toBe(true);
  } finally {
    await admin.close();
  }
  const before = await groupState(env.postgres);

  // Big Tuna uploads an avatar from the page they still have open.
  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: onePixelPng,
  });
  const [uploaded] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/SetGroupImage"),
    ),
    upload.click(),
  ]);
  expect(uploaded.status()).toBe(403);
  // And removes the banner, by a call of their own.
  const removed = await rpc(page, gamma.url, "GroupsService/RemoveGroupImage", {
    groupId: DIGIT_2025_ID,
    kind: "GROUP_IMAGE_KIND_BANNER",
  });
  expect(removed.status()).toBe(403);

  expect(await groupState(env.postgres)).toEqual(before);
});

/** The group's version and images, as Gamma holds them. */
async function groupState(postgres: StartedPostgreSqlContainer) {
  return {
    version: await sql(
      postgres,
      `SELECT version FROM g_group WHERE group_id = '${DIGIT_2025_ID}'`,
    ),
    images: await sql(
      postgres,
      `SELECT coalesce(avatar_uri, '') || ' ' || coalesce(banner_uri, '')
       FROM g_group_images_uri WHERE group_id = '${DIGIT_2025_ID}'`,
    ),
  };
}

async function sql(
  postgres: StartedPostgreSqlContainer,
  query: string,
): Promise<string> {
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
  return result.stdout.trim();
}
