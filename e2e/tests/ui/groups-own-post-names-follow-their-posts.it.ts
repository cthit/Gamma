import type { Page } from "@playwright/test";
import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const CHAIRMAN_ID = "7bb1db15-730d-4864-bfc3-99abe7c0ccf8";
const VICE_CHAIRMAN_ID = "524db9a7-e8be-403e-a07c-a41803ea5ee7";

test("each of your own post names stays with its post when the group gets another post of yours", async ({
  page,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const card = articleByHeading(page, "Your unofficial post names");
  const chairman = card.getByLabel("Chairman", { exact: true });
  const viceChairman = card.getByLabel("Vice-chairman", { exact: true });
  await expect(chairman).toBeVisible();
  await expect(viceChairman).toHaveCount(0);
  await chairman.fill("Big boss");

  // Meanwhile Big Tuna becomes vice-chairman of the group as well.
  await sql(
    env.postgres,
    `INSERT INTO g_membership (created_at, user_id, group_id, post_id, unofficial_post_name)
     SELECT now(), user_id, '${DIGIT_2025_ID}', '${VICE_CHAIRMAN_ID}', 'Second in command'
     FROM g_user WHERE cid = 'jhalpert'`,
  );

  // Saving loads the group again, with both posts.
  await save(page);
  await expect(chairman).toHaveValue("Big boss");
  await expect(viceChairman).toHaveValue("Second in command");
  expect(await ownName(env.postgres, VICE_CHAIRMAN_ID)).toBe(
    "Second in command",
  );

  // The new post's name can be changed, and an error shows at its own field.
  await viceChairman.fill("x".repeat(51));
  await save(page, false);
  await expect(viceChairman).toHaveAttribute("aria-invalid", "true");
  await expect(chairman).not.toHaveAttribute("aria-invalid", "true");

  await viceChairman.fill("Deputy boss");
  await save(page);
  await expect(chairman).toHaveValue("Big boss");
  await expect(viceChairman).toHaveValue("Deputy boss");
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Big boss");
  expect(await ownName(env.postgres, VICE_CHAIRMAN_ID)).toBe("Deputy boss");
});

test("your own post names follow what is saved after saving, so a later save never undoes a change made since", async ({
  page,
  env,
  gamma,
}) => {
  await sql(
    env.postgres,
    `INSERT INTO g_membership (created_at, user_id, group_id, post_id, unofficial_post_name)
     SELECT now(), user_id, '${DIGIT_2025_ID}', '${VICE_CHAIRMAN_ID}', 'Second in command'
     FROM g_user WHERE cid = 'jhalpert'`,
  );
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const card = articleByHeading(page, "Your unofficial post names");
  const chairman = card.getByLabel("Chairman", { exact: true });
  const viceChairman = card.getByLabel("Vice-chairman", { exact: true });
  await chairman.fill("Big boss");

  // Right after the save, before the page loads the group again, an admin gives the post another
  // name.
  await page.route(
    (url) => url.pathname.endsWith(".GroupsService/GetGroup"),
    async (route) => {
      await sql(
        env.postgres,
        `UPDATE g_membership m SET unofficial_post_name = 'Head honcho' FROM g_user u
         WHERE u.user_id = m.user_id AND u.cid = 'jhalpert'
           AND m.group_id = '${DIGIT_2025_ID}' AND m.post_id = '${CHAIRMAN_ID}'`,
      );
      await route.continue();
    },
    { times: 1 },
  );
  await save(page);
  await expect(chairman).toHaveValue("Head honcho");

  // Saving another post's name keeps the admin's change.
  await viceChairman.fill("Deputy boss");
  await save(page);
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Head honcho");
  expect(await ownName(env.postgres, VICE_CHAIRMAN_ID)).toBe("Deputy boss");
});

async function save(page: Page, ok = true): Promise<void> {
  const [response] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateMyPostNames"),
    ),
    articleByHeading(page, "Your unofficial post names")
      .getByRole("button", { name: "Save", exact: true })
      .click(),
  ]);
  expect(response.ok()).toBe(ok);
  if (ok) {
    await expect(
      page.getByText("Your unofficial post names were saved."),
    ).toBeVisible();
  }
}

async function ownName(
  postgres: StartedPostgreSqlContainer,
  postId: string,
): Promise<string> {
  return sql(
    postgres,
    `SELECT m.unofficial_post_name FROM g_membership m JOIN g_user u USING (user_id)
     WHERE u.cid = 'jhalpert' AND m.group_id = '${DIGIT_2025_ID}' AND m.post_id = '${postId}'`,
  );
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
