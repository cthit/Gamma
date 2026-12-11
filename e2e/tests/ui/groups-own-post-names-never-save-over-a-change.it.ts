import type { Page } from "@playwright/test";
import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";

// A member names their own posts from the group's page or from home. A save sends only the names
// the member changed, each with the name it was changed from, and Gamma saves all of them or none:
// a name that someone else changed since the page loaded is never saved over.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const CHAIRMAN_ID = "7bb1db15-730d-4864-bfc3-99abe7c0ccf8";
const VICE_CHAIRMAN_ID = "524db9a7-e8be-403e-a07c-a41803ea5ee7";
const CHANGED_MEANWHILE = "Someone else changed your unofficial post name";

test("saving one of your post names keeps an admin's change of another made meanwhile", async ({
  page,
  env,
  gamma,
}) => {
  await openGroup(page, gamma.url, env.postgres);
  const card = articleByHeading(page, "Your unofficial post names");

  // Before the page loads the group again, an admin gives the chairman another name.
  await renameChairman(env.postgres, "Head honcho");
  await card.getByLabel("Vice-chairman", { exact: true }).fill("Deputy boss");
  expect((await save(page)).ok()).toBe(true);
  await expect(
    page.getByText("Your unofficial post names were saved."),
  ).toBeVisible();

  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Head honcho");
  expect(await ownName(env.postgres, VICE_CHAIRMAN_ID)).toBe("Deputy boss");
  await expect(card.getByLabel("Chairman", { exact: true })).toHaveValue(
    "Head honcho",
  );
});

test("a post name that an admin changed meanwhile is not saved over, and the page offers to reload", async ({
  page,
  env,
  gamma,
}) => {
  await openGroup(page, gamma.url, env.postgres);
  const card = articleByHeading(page, "Your unofficial post names");
  const chairman = card.getByLabel("Chairman", { exact: true });
  await chairman.fill("Big boss");
  await card.getByLabel("Vice-chairman", { exact: true }).fill("Deputy boss");

  await renameChairman(env.postgres, "Head honcho");
  expect((await save(page)).status()).toBe(409);
  const alert = page.getByRole("alert").filter({ hasText: CHANGED_MEANWHILE });
  await expect(alert).toBeVisible();

  // Neither name was saved.
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Head honcho");
  expect(await ownName(env.postgres, VICE_CHAIRMAN_ID)).toBe(
    "Second in command",
  );

  await alert.getByRole("button", { name: "Reload" }).click();
  await expect(chairman).toHaveValue("Head honcho");
});

test("a save of several post names that fails for one of them saves none", async ({
  page,
  env,
  gamma,
}) => {
  const before = await ownName(env.postgres, CHAIRMAN_ID);
  await openGroup(page, gamma.url, env.postgres);
  const card = articleByHeading(page, "Your unofficial post names");
  await card.getByLabel("Chairman", { exact: true }).fill("Big boss");
  await card.getByLabel("Vice-chairman", { exact: true }).fill("Deputy boss");

  // Meanwhile Big Tuna is no longer vice-chairman.
  await sql(
    env.postgres,
    `DELETE FROM g_membership m USING g_user u
     WHERE u.user_id = m.user_id AND u.cid = 'jhalpert'
       AND m.group_id = '${DIGIT_2025_ID}' AND m.post_id = '${VICE_CHAIRMAN_ID}'`,
  );
  expect((await save(page)).status()).toBe(404);
  await expect(
    page
      .getByRole("alert")
      .filter({ hasText: "You don't have that post in the group" }),
  ).toBeVisible();

  // The chairman's name, saved before the vice-chairman's turned out to be gone, was rolled back.
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe(before);
});

test("your own name for a post on home is not saved over a change made meanwhile", async ({
  page,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const ownPostName = page.getByLabel(
    "Your own name for Chairman in digIT 25",
    {
      exact: true,
    },
  );
  await ownPostName.fill("Big boss");

  await renameChairman(env.postgres, "Head honcho");
  const [response] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateMyPostNames"),
    ),
    ownPostName.press("Enter"),
  ]);
  expect(response.status()).toBe(409);
  await expect(
    page.getByRole("alert").filter({ hasText: CHANGED_MEANWHILE }),
  ).toBeVisible();
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Head honcho");
});

test("your own name for a post on home is not saved over a change that home loaded while you typed", async ({
  page,
  env,
  gamma,
}) => {
  // Home's data is loaded again once it is 30 seconds old and the window gets the focus back.
  await page.clock.install();
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const ownPostName = page.getByLabel(
    "Your own name for Chairman in digIT 25",
    { exact: true },
  );
  await ownPostName.fill("Big boss");

  // An admin renames it, and home loads it while the member still has "Big boss" typed.
  await renameChairman(env.postgres, "Head honcho");
  await page.clock.fastForward(31_000);
  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.url().endsWith(".MeService/GetMe") && response.ok(),
    ),
    page.evaluate(() => window.dispatchEvent(new Event("visibilitychange"))),
  ]);
  await expect(ownPostName).toHaveValue("Big boss");

  // The member never saw "Head honcho", so the save is not made over it.
  const [response] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateMyPostNames"),
    ),
    ownPostName.press("Enter"),
  ]);
  expect(response.status()).toBe(409);
  const alert = page.getByRole("alert").filter({ hasText: CHANGED_MEANWHILE });
  await expect(alert.getByRole("button", { name: "Reload" })).toBeVisible();
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Head honcho");
});

test("a saved post name stays shown when loading the group again fails", async ({
  page,
  env,
  gamma,
}) => {
  await openGroup(page, gamma.url, env.postgres);
  const chairman = articleByHeading(
    page,
    "Your unofficial post names",
  ).getByLabel("Chairman", { exact: true });

  // From now on, loading the group fails.
  await page.route("**/rpc/gamma.web.v1.GroupsService/GetGroup", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ code: "unavailable", message: "Unavailable" }),
    }),
  );
  await chairman.fill("Big boss");
  const loadedAgain = page.waitForResponse((response) =>
    response.url().endsWith(".GroupsService/GetGroup"),
  );
  expect((await save(page)).ok()).toBe(true);
  expect((await loadedAgain).status()).toBe(503);
  await expect(
    page.getByText("Your unofficial post names were saved."),
  ).toBeVisible();
  await expect(chairman).toHaveValue("Big boss");

  // The next change is one from the name saved, which Gamma has.
  await chairman.fill("Bigger boss");
  expect((await save(page)).ok()).toBe(true);
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Bigger boss");
});

test("a post name that Gamma saved trimmed is shown so and not sent again", async ({
  page,
  env,
  gamma,
}) => {
  await openGroup(page, gamma.url, env.postgres);
  const card = articleByHeading(page, "Your unofficial post names");
  const chairman = card.getByLabel("Chairman", { exact: true });
  await chairman.fill("Big boss ");
  expect((await save(page)).ok()).toBe(true);
  await expect(chairman).toHaveValue("Big boss");

  // The next save sends only the name changed since.
  await card.getByLabel("Vice-chairman", { exact: true }).fill("Deputy boss");
  const [request] = await Promise.all([
    page.waitForRequest((request) =>
      request.url().endsWith(".GroupsService/UpdateMyPostNames"),
    ),
    save(page),
  ]);
  const body = request.postDataBuffer() ?? Buffer.alloc(0);
  expect(body.includes(VICE_CHAIRMAN_ID)).toBe(true);
  expect(body.includes(CHAIRMAN_ID)).toBe(false);
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Big boss");
  expect(await ownName(env.postgres, VICE_CHAIRMAN_ID)).toBe("Deputy boss");
});

test("a save that is refused once you have left the page still says so", async ({
  page,
  env,
  gamma,
}) => {
  await openGroup(page, gamma.url, env.postgres);
  const card = articleByHeading(page, "Your unofficial post names");
  await card.getByLabel("Chairman", { exact: true }).fill("Big boss");
  await renameChairman(env.postgres, "Head honcho");

  // Gamma answers once the member has gone to another page.
  let release = () => {
    // Replaced below.
  };
  const left = new Promise<void>((resolve) => {
    release = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.GroupsService/UpdateMyPostNames",
    async (route) => {
      await left;
      await route.continue();
    },
  );
  const answered = page.waitForResponse((response) =>
    response.url().endsWith(".GroupsService/UpdateMyPostNames"),
  );
  await card.getByRole("button", { name: "Save", exact: true }).click();
  await page.getByRole("link", { name: "Groups", exact: true }).first().click();
  await expect(page).toHaveURL(`${gamma.url}/groups`);
  release();
  expect((await answered).status()).toBe(409);

  // The page it offered to reload is gone, so it only says what happened.
  const alert = page.getByRole("alert").filter({ hasText: CHANGED_MEANWHILE });
  await expect(alert).toBeVisible();
  await expect(alert.getByRole("button", { name: "Reload" })).toHaveCount(0);
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Head honcho");
});

test("your own name for a post on home that is refused once you have left home still says so", async ({
  page,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page
    .getByLabel("Your own name for Chairman in digIT 25", { exact: true })
    .fill("Big boss");
  await renameChairman(env.postgres, "Head honcho");

  // Gamma answers once the member has gone to another page.
  let release = () => {
    // Replaced below.
  };
  const left = new Promise<void>((resolve) => {
    release = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.GroupsService/UpdateMyPostNames",
    async (route) => {
      await left;
      await route.continue();
    },
  );
  const answered = page.waitForResponse((response) =>
    response.url().endsWith(".GroupsService/UpdateMyPostNames"),
  );
  await page
    .getByLabel("Your own name for Chairman in digIT 25", { exact: true })
    .press("Enter");
  await page.getByRole("link", { name: "Groups", exact: true }).first().click();
  await expect(page).toHaveURL(`${gamma.url}/groups`);
  // Home is no longer shown.
  await expect(
    page.getByLabel("Your own name for Chairman in digIT 25", { exact: true }),
  ).toHaveCount(0);
  release();
  expect((await answered).status()).toBe(409);

  // Home, which it offered to reload, is gone, so it only says what happened.
  const alert = page.getByRole("alert").filter({ hasText: CHANGED_MEANWHILE });
  await expect(alert).toBeVisible();
  await expect(alert.getByRole("button", { name: "Reload" })).toHaveCount(0);
  expect(await ownName(env.postgres, CHAIRMAN_ID)).toBe("Head honcho");
});

/** Big Tuna, chairman of digIT 25, becomes vice-chairman as well, and opens the group. */
async function openGroup(
  page: Page,
  baseUrl: string,
  postgres: StartedPostgreSqlContainer,
): Promise<void> {
  await sql(
    postgres,
    `INSERT INTO g_membership (created_at, user_id, group_id, post_id, unofficial_post_name)
     SELECT now(), user_id, '${DIGIT_2025_ID}', '${VICE_CHAIRMAN_ID}', 'Second in command'
     FROM g_user WHERE cid = 'jhalpert'`,
  );
  await login(page, baseUrl, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${baseUrl}/groups/${DIGIT_2025_ID}`);
  await expect(
    articleByHeading(page, "Your unofficial post names").getByLabel(
      "Vice-chairman",
      { exact: true },
    ),
  ).toHaveValue("Second in command");
}

async function save(page: Page) {
  const [response] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateMyPostNames"),
    ),
    articleByHeading(page, "Your unofficial post names")
      .getByRole("button", { name: "Save", exact: true })
      .click(),
  ]);
  return response;
}

/** An admin gives Big Tuna's chairman post another name, as editing the group does. */
async function renameChairman(
  postgres: StartedPostgreSqlContainer,
  name: string,
): Promise<void> {
  await sql(
    postgres,
    `UPDATE g_membership m SET unofficial_post_name = '${name}' FROM g_user u
     WHERE u.user_id = m.user_id AND u.cid = 'jhalpert'
       AND m.group_id = '${DIGIT_2025_ID}' AND m.post_id = '${CHAIRMAN_ID}'`,
  );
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
