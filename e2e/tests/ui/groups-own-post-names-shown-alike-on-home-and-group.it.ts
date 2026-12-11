import type { Page, Route } from "@playwright/test";
import type { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

// A member names their own posts on home and on the group's page. Each page sends the name it shows
// as the one the member changed, and Gamma refuses a change from a name that is no longer the
// saved one. So a name saved on one page must be the one the other shows, also when that page was
// loaded before and is opened again from what the browser has kept.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const CHAIRMAN_ID = "7bb1db15-730d-4864-bfc3-99abe7c0ccf8";
const VICE_CHAIRMAN_ID = "524db9a7-e8be-403e-a07c-a41803ea5ee7";
const UPDATE = ".GroupsService/UpdateMyPostNames";

test("a post name saved on home is shown on the group's page opened again", async ({
  page,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  // The group's page is loaded first, then home.
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const onGroup = articleByHeading(
    page,
    "Your unofficial post names",
  ).getByLabel("Chairman", { exact: true });
  await expect(onGroup).toBeVisible();
  await page.getByRole("link", { name: "Home", exact: true }).click();

  const onHome = page.getByLabel("Your own name for Chairman in digIT 25", {
    exact: true,
  });
  await onHome.fill("Big boss");
  expect((await saveWith(page, onHome.press("Enter"))).ok()).toBe(true);

  // Back on the group's page, while what was loaded of it is still fresh.
  await page.goBack();
  await expect(onGroup).toHaveValue("Big boss");

  // A change from there is a change from the name saved, which Gamma has.
  await onGroup.fill("Bigger boss");
  expect((await saveOnGroup(page)).ok()).toBe(true);
  expect(await ownName(env.postgres, "jhalpert", CHAIRMAN_ID)).toBe(
    "Bigger boss",
  );
});

test("a post name saved on the group's page is shown on home opened again", async ({
  page,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const onGroup = articleByHeading(
    page,
    "Your unofficial post names",
  ).getByLabel("Chairman", { exact: true });
  await expect(onGroup).toBeVisible();
  // Home is loaded, then the group's page is opened again.
  await page.getByRole("link", { name: "Home", exact: true }).click();
  const onHome = page.getByLabel("Your own name for Chairman in digIT 25", {
    exact: true,
  });
  await expect(onHome).toBeVisible();
  await page.goBack();

  await onGroup.fill("Big boss");
  expect((await saveOnGroup(page)).ok()).toBe(true);

  // Home again, while what was loaded of it is still fresh.
  await page.goForward();
  await expect(onHome).toHaveValue("Big boss");

  await onHome.fill("Bigger boss");
  expect((await saveWith(page, onHome.press("Enter"))).ok()).toBe(true);
  expect(await ownName(env.postgres, "jhalpert", CHAIRMAN_ID)).toBe(
    "Bigger boss",
  );
});

test("home loading again from before a save doesn't show the name from before it", async ({
  page,
  env,
  gamma,
}) => {
  // Home's data is loaded again once it is 30 seconds old and the window gets the focus back.
  await page.clock.install();
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const onHome = page.getByLabel("Your own name for Chairman in digIT 25", {
    exact: true,
  });
  // Gamma has another name for it now.
  await expect(onHome).not.toHaveValue("Big boss");
  await onHome.fill("Big boss");

  // Home starts loading again: Gamma reads the name now, before the save, and the answer only
  // arrives once the name is saved.
  let release = () => {
    // Replaced below.
  };
  const saved = new Promise<void>((resolve) => {
    release = resolve;
  });
  let gammaRead: (ok: boolean) => void = () => {
    // Replaced below.
  };
  const read = new Promise<boolean>((resolve) => {
    gammaRead = resolve;
  });
  let answered: Promise<void> | undefined;
  await page.route(
    "**/rpc/gamma.web.v1.MeService/GetMe",
    (route) => {
      answered = answerLater(route, gamma.url, saved, gammaRead);
      return answered;
    },
    { times: 1 },
  );
  await page.clock.fastForward(31_000);
  await Promise.all([
    page.waitForRequest((request) =>
      request.url().endsWith(".MeService/GetMe"),
    ),
    page.evaluate(() => window.dispatchEvent(new Event("visibilitychange"))),
  ]);
  // Gamma answered as it is now, with the name from before the save.
  expect(await read).toBe(true);

  // Home loads again once after the save, from a call made after it.
  const loadsAfterSave: string[] = [];
  page.on("request", (request) => {
    if (request.url().endsWith(".MeService/GetMe")) {
      loadsAfterSave.push(request.url());
    }
  });
  expect((await saveWith(page, onHome.press("Enter"))).ok()).toBe(true);
  await expect(
    page.getByText("Saved your own name for Chairman", { exact: true }),
  ).toBeVisible();
  release();
  await answered;
  // The page has had the time to show that answer, had it kept it.
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 1000)),
  );

  // The answer read before the save doesn't bring back the name from before it.
  await expect(onHome).toHaveValue("Big boss");
  expect(loadsAfterSave).toHaveLength(1);
  await onHome.fill("Bigger boss");
  expect((await saveWith(page, onHome.press("Enter"))).ok()).toBe(true);
  expect(await ownName(env.postgres, "jhalpert", CHAIRMAN_ID)).toBe(
    "Bigger boss",
  );
});

test("an admin's edit of a group opened again after naming their own post on home starts from the name and version saved", async ({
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
  await expect(
    page.getByRole("button", { name: "Edit", exact: true }),
  ).toBeVisible();
  await page.getByRole("link", { name: "Home", exact: true }).click();

  const onHome = page.getByLabel(
    "Your own name for Vice-chairman in digIT 25",
    {
      exact: true,
    },
  );
  await onHome.fill("Deputy boss");
  expect((await saveWith(page, onHome.press("Enter"))).ok()).toBe(true);

  // The group's page is opened again from what was loaded of it, and loading it again takes long.
  let release = () => {
    // Replaced below.
  };
  const done = new Promise<void>((resolve) => {
    release = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.GroupsService/GetGroup",
    async (route) => {
      await done;
      await route.continue().catch(() => undefined);
    },
  );
  await page.goBack();
  await expect(
    articleByHeading(page, "Your unofficial post names").getByLabel(
      "Vice-chairman",
      { exact: true },
    ),
  ).toHaveValue("Deputy boss");

  // The admin's edit starts from the group as it is now, the name just saved included.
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
  expect(await ownName(env.postgres, cid, VICE_CHAIRMAN_ID)).toBe(
    "Deputy boss",
  );
  release();
});

/**
 * Answers a call with what Gamma answers now, once `later` has happened. `read` is called once
 * Gamma has answered, with whether it answered with success.
 */
async function answerLater(
  route: Route,
  baseUrl: string,
  later: Promise<void>,
  read: (ok: boolean) => void,
): Promise<void> {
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
  try {
    await route.fulfill({ response });
  } catch {
    // The page gave up on the call meanwhile.
  }
}

/** Saves the names of the group's page. */
function saveOnGroup(page: Page) {
  return saveWith(
    page,
    articleByHeading(page, "Your unofficial post names")
      .getByRole("button", { name: "Save", exact: true })
      .click(),
  );
}

async function saveWith(page: Page, action: Promise<void>) {
  const [response] = await Promise.all([
    page.waitForResponse((response) => response.url().endsWith(UPDATE)),
    action,
  ]);
  return response;
}

async function ownName(
  postgres: StartedPostgreSqlContainer,
  cid: string,
  postId: string,
): Promise<string> {
  return sql(
    postgres,
    `SELECT coalesce(m.unofficial_post_name, '') FROM g_membership m JOIN g_user u USING (user_id)
     WHERE u.cid = '${cid}' AND m.group_id = '${DIGIT_2025_ID}' AND m.post_id = '${postId}'`,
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
