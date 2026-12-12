import { signal } from "../../helpers/hold-calls";
import type { Route } from "@playwright/test";
import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const VICE_CHAIRMAN_ID = "524db9a7-e8be-403e-a07c-a41803ea5ee7";

test("a late answer to a post name saved on home doesn't show that name on a group loaded after a newer change", async ({
  page,
  env,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await sql(
    env.postgres,
    `INSERT INTO g_membership (created_at, user_id, group_id, post_id, unofficial_post_name)
     SELECT now(), user_id, '${DIGIT_2025_ID}', '${VICE_CHAIRMAN_ID}', NULL
     FROM g_user WHERE cid = '${cid}'`,
  );
  await login(page, gamma.url, cid, password, "admin");

  const { promise: later, resolve: release } = signal();
  const { promise: saved, resolve: gammaSaved } =
    Promise.withResolvers<boolean>();
  let answered: Promise<void> | undefined;
  await page.route(
    "**/rpc/gamma.web.v1.GroupsService/UpdateMyPostNames",
    (route) => {
      answered = answerLater(route, gamma.url, later, gammaSaved);
      return answered;
    },
    { times: 1 },
  );
  const onHome = page.getByLabel(
    "Your own name for Vice-chairman in digIT 25",
    { exact: true },
  );
  await onHome.fill("Deputy boss");
  await onHome.press("Enter");
  expect(await saved).toBe(true);

  const newer = "Assistant to the regional manager";
  await sql(
    env.postgres,
    `UPDATE g_membership SET unofficial_post_name = '${newer}'
     WHERE group_id = '${DIGIT_2025_ID}' AND post_id = '${VICE_CHAIRMAN_ID}'
       AND user_id = (SELECT user_id FROM g_user WHERE cid = '${cid}');
     UPDATE g_group SET version = version + 1 WHERE group_id = '${DIGIT_2025_ID}'`,
  );

  await page.getByRole("link", { name: "digIT 25", exact: true }).click();
  await page
    .getByRole("region", { name: "digIT 25", exact: true })
    .getByRole("link", { name: "Edit group", exact: true })
    .click();
  const onGroup = articleByHeading(
    page,
    "Your unofficial post names",
  ).getByLabel("Vice-chairman", { exact: true });
  await expect(onGroup).toHaveValue(newer);

  const { promise: unblocked, resolve: unblock } = signal();
  await page.route(
    "**/rpc/gamma.web.v1.GroupsService/GetGroup",
    async (route) => {
      await unblocked;
      await route.continue().catch(() => undefined);
    },
  );

  release();
  await answered;
  await expect(
    page.getByText("Saved your own name for Vice-chairman", { exact: true }),
  ).toBeVisible();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  await expect(onGroup).toHaveValue(newer);

  await page.getByRole("button", { name: "Edit", exact: true }).click();
  const [edited] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateGroup"),
    ),
    articleByHeading(page, "Edit group details")
      .getByRole("button", { name: "Save", exact: true })
      .click(),
  ]);
  expect(edited.status()).toBe(200);
  expect(
    await sql(
      env.postgres,
      `SELECT coalesce(m.unofficial_post_name, '') FROM g_membership m JOIN g_user u USING (user_id)
       WHERE u.cid = '${cid}' AND m.group_id = '${DIGIT_2025_ID}' AND m.post_id = '${VICE_CHAIRMAN_ID}'`,
    ),
  ).toBe(newer);
  unblock();
});

async function answerLater(
  route: Route,
  baseUrl: string,
  later: Promise<void>,
  read: (ok: boolean) => void,
): Promise<void> {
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
