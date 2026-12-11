import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const PBEESLY_ID = "ec8987d7-4087-461d-bed5-9365086b6e3b";

// A valid 1x1 PNG.
const onePixelPng = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

test("a member changing the group's banner and avatar keeps the group's locked members", async ({
  page,
  env,
  gamma,
}) => {
  // Pam-Pam is in digIT 25 with Big Tuna. There is no UI to lock a user.
  await sql(
    env.postgres,
    `UPDATE g_user SET locked = true WHERE user_id = '${PBEESLY_ID}'`,
  );
  const pamIsMember = async () =>
    (await sql(
      env.postgres,
      `SELECT count(*) FROM g_membership
       WHERE group_id = '${DIGIT_2025_ID}' AND user_id = '${PBEESLY_ID}'`,
    )) === "1";
  expect(await pamIsMember()).toBe(true);

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);

  for (const kind of ["banner", "avatar"]) {
    await page
      .getByLabel(`Choose a new ${kind}`, { exact: true })
      .setInputFiles({
        name: `${kind}.png`,
        mimeType: "image/png",
        buffer: onePixelPng,
      });
    const [uploaded] = await Promise.all([
      page.waitForResponse((response) =>
        response.url().endsWith(".GroupsService/SetGroupImage"),
      ),
      page.getByRole("button", { name: `Upload ${kind}` }).click(),
    ]);
    expect(uploaded.ok()).toBe(true);
  }

  // Big Tuna can't see Pam-Pam, but changing the group's images must not
  // remove her from the group.
  expect(await pamIsMember()).toBe(true);
});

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
