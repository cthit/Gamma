import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

// A save of a post name is shown in the group the page holds only when that group is the one the
// save changed. A group that misses other changes made before is left as it is, to load again. The
// field still shows the name that was saved, and the next save changes from it, also while the
// group can't load again: showing the name from before would have that save refused.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const VICE_CHAIRMAN_ID = "524db9a7-e8be-403e-a07c-a41803ea5ee7";
const TREASURER_ID = "844067b3-e95d-4a28-a586-7388f155b8fb";

test("a post name saved on a group page that is two changes behind stays in its field, and the next save changes from it", async ({
  page,
  env,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  // The admin is vice-chairman of digIT 25.
  await sql(
    env.postgres,
    `INSERT INTO g_membership (created_at, user_id, group_id, post_id, unofficial_post_name)
     SELECT now(), user_id, '${DIGIT_2025_ID}', '${VICE_CHAIRMAN_ID}', NULL
     FROM g_user WHERE cid = '${cid}'`,
  );
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const field = articleByHeading(page, "Your unofficial post names").getByLabel(
    "Vice-chairman",
    { exact: true },
  );
  await expect(field).toHaveValue("");

  // The group is changed twice meanwhile, which the page doesn't load.
  await sql(
    env.postgres,
    `UPDATE g_group SET version = version + 2 WHERE group_id = '${DIGIT_2025_ID}'`,
  );
  // From now on, loading the group fails.
  await page.route("**/rpc/gamma.web.v1.GroupsService/GetGroup", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ code: "unavailable", message: "Unavailable" }),
    }),
  );

  const save = async (name: string) => {
    await field.fill(name);
    const [response] = await Promise.all([
      page.waitForResponse((response) =>
        response.url().endsWith(".GroupsService/UpdateMyPostNames"),
      ),
      field.press("Enter"),
    ]);
    return response;
  };

  expect((await save("Deputy boss")).ok()).toBe(true);
  await expect(field).toBeEnabled();
  await expect(field).toHaveValue("Deputy boss");

  expect((await save("Assistant to the regional manager")).ok()).toBe(true);
  await expect(field).toBeEnabled();
  await expect(field).toHaveValue("Assistant to the regional manager");
  expect(
    await sql(
      env.postgres,
      `SELECT coalesce(m.unofficial_post_name, '') FROM g_membership m JOIN g_user u USING (user_id)
       WHERE u.cid = '${cid}' AND m.group_id = '${DIGIT_2025_ID}' AND m.post_id = '${VICE_CHAIRMAN_ID}'`,
    ),
  ).toBe("Assistant to the regional manager");
});

test("post names of two posts saved on a group page that is two changes behind both stay shown, and saving nothing changes nothing", async ({
  page,
  env,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  // The admin is vice-chairman and treasurer of digIT 25.
  for (const postId of [VICE_CHAIRMAN_ID, TREASURER_ID]) {
    await sql(
      env.postgres,
      `INSERT INTO g_membership (created_at, user_id, group_id, post_id, unofficial_post_name)
       SELECT now(), user_id, '${DIGIT_2025_ID}', '${postId}', NULL
       FROM g_user WHERE cid = '${cid}'`,
    );
  }
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const card = articleByHeading(page, "Your unofficial post names");
  const viceChairman = card.getByLabel("Vice-chairman", { exact: true });
  const treasurer = card.getByLabel("Treasurer", { exact: true });
  await expect(viceChairman).toHaveValue("");
  await expect(treasurer).toHaveValue("");

  // The group is changed twice meanwhile, which the page doesn't load.
  await sql(
    env.postgres,
    `UPDATE g_group SET version = version + 2 WHERE group_id = '${DIGIT_2025_ID}'`,
  );
  // From now on, loading the group fails.
  await page.route("**/rpc/gamma.web.v1.GroupsService/GetGroup", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ code: "unavailable", message: "Unavailable" }),
    }),
  );
  let saves = 0;
  page.on("request", (request) => {
    if (request.url().endsWith(".GroupsService/UpdateMyPostNames")) {
      saves += 1;
    }
  });

  const save = async (field: typeof treasurer, name: string) => {
    await field.fill(name);
    const [response] = await Promise.all([
      page.waitForResponse((response) =>
        response.url().endsWith(".GroupsService/UpdateMyPostNames"),
      ),
      field.press("Enter"),
    ]);
    expect(response.ok()).toBe(true);
    await expect(field).toBeEnabled();
  };

  await save(viceChairman, "Deputy boss");
  await save(treasurer, "Money boss");
  // Each save answers with the name it changed only: both stay shown.
  await expect(viceChairman).toHaveValue("Deputy boss");
  await expect(treasurer).toHaveValue("Money boss");

  // Saving nothing sends nothing, and changes nothing.
  await treasurer.press("Enter");
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  expect(saves).toBe(2);
  await expect(viceChairman).toHaveValue("Deputy boss");
  await expect(treasurer).toHaveValue("Money boss");

  // And the next save changes from the names that were saved.
  await save(viceChairman, "Assistant to the regional manager");
  await expect(viceChairman).toHaveValue("Assistant to the regional manager");
  await expect(treasurer).toHaveValue("Money boss");
  expect(
    await sql(
      env.postgres,
      `SELECT string_agg(coalesce(m.unofficial_post_name, ''), ',' ORDER BY m.post_id)
       FROM g_membership m JOIN g_user u USING (user_id)
       WHERE u.cid = '${cid}' AND m.group_id = '${DIGIT_2025_ID}'`,
    ),
  ).toBe("Assistant to the regional manager,Money boss");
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
