import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { rpcJson } from "../../helpers/rpc";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";

/**
 * Makes the page refetch what it shows, as when the user comes back to the tab a while later.
 * Needs the clock installed before the page was loaded.
 */
async function refetchLikeAfterAWhile(page: Page) {
  await page.clock.fastForward("02:00");
  await page.evaluate(() => {
    window.dispatchEvent(new Event("visibilitychange"));
  });
}

test("a post edited by someone else while its form is open is not saved over, even once the page shows their change", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );
  const emailPrefix = uniqueCid("ep");
  const { id } = await rpcJson<{ id: string }>(
    page,
    gamma.url,
    "PostService/CreatePost",
    {
      svName: uniqueLabel("Sv post"),
      enName: uniqueLabel("En post"),
      emailPrefix,
    },
  );

  await page.clock.install();
  await page.goto(`${gamma.url}/posts/${id}`);
  await page.getByRole("button", { name: "Edit post" }).click();
  const mine = uniqueLabel("Mine");
  await page.getByLabel("English name", { exact: true }).fill(mine);

  // Someone else renames the post meanwhile.
  const theirs = uniqueLabel("Theirs");
  const post = await rpcJson<{ svName: string; version?: number }>(
    page,
    gamma.url,
    "PostService/GetPost",
    { id },
  );
  await rpcJson(page, gamma.url, "PostService/UpdatePost", {
    id,
    version: post.version ?? 0,
    svName: post.svName,
    enName: theirs,
    emailPrefix,
  });

  // The page around the form shows their change, and the form keeps what was typed.
  await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".PostService/GetPost"),
    ),
    refetchLikeAfterAWhile(page),
  ]);
  await expect(
    page.getByRole("heading", { level: 2, name: theirs, exact: true }),
  ).toBeVisible();
  await expect(page.getByLabel("English name", { exact: true })).toHaveValue(
    mine,
  );

  const [refused] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".PostService/UpdatePost"),
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);
  expect(refused.status()).toBe(409);
  await expect(page.getByRole("alert")).toContainText(
    "modified by someone else",
  );
  const saved = await rpcJson<{ enName: string }>(
    page,
    gamma.url,
    "PostService/GetPost",
    { id },
  );
  expect(saved.enName).toBe(theirs);
});

test("a post edit that is refused once the admin has left the page still says so", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
    "admin",
  );
  const emailPrefix = uniqueCid("ep");
  const { id } = await rpcJson<{ id: string }>(
    page,
    gamma.url,
    "PostService/CreatePost",
    {
      svName: uniqueLabel("Sv post"),
      enName: uniqueLabel("En post"),
      emailPrefix,
    },
  );
  await page.goto(`${gamma.url}/posts/${id}`);
  await page.getByRole("button", { name: "Edit post" }).click();
  await page
    .getByLabel("English name", { exact: true })
    .fill(uniqueLabel("Mine"));

  // Someone else renames the post meanwhile.
  const theirs = uniqueLabel("Theirs");
  const post = await rpcJson<{ svName: string; version?: number }>(
    page,
    gamma.url,
    "PostService/GetPost",
    { id },
  );
  await rpcJson(page, gamma.url, "PostService/UpdatePost", {
    id,
    version: post.version ?? 0,
    svName: post.svName,
    enName: theirs,
    emailPrefix,
  });

  // Gamma answers once the admin has gone to another page.
  let release = () => {
    // Replaced below.
  };
  const left = new Promise<void>((resolve) => {
    release = resolve;
  });
  const isSave = (url: URL) => url.pathname.endsWith(".PostService/UpdatePost");
  await page.route(isSave, async (route) => {
    await left;
    await route.continue();
  });
  const answered = page.waitForResponse((response) =>
    isSave(new URL(response.url())),
  );
  await page.getByRole("button", { name: "Save" }).click();
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await expect(page).toHaveURL(`${gamma.url}/`);
  release();
  expect((await answered).status()).toBe(409);

  // The page it would offer to reload is gone, so it only says what happened.
  const alert = page
    .getByRole("alert")
    .filter({ hasText: "modified by someone else" });
  await expect(alert).toBeVisible();
  await expect(alert.getByRole("button", { name: "Reload" })).toHaveCount(0);
  const saved = await rpcJson<{ enName: string }>(
    page,
    gamma.url,
    "PostService/GetPost",
    { id },
  );
  expect(saved.enName).toBe(theirs);
});
