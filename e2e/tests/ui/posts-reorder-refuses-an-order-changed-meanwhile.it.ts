import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { rpcJson } from "../../helpers/rpc";
import { sql } from "../../helpers/sql";

interface Posts {
  posts: { id: string; enName: string }[];
}

const shownOrder = (page: Page) =>
  page
    .getByRole("button", { name: /^Move .* up$/ })
    .evaluateAll((buttons) =>
      buttons.map((button) =>
        (button.getAttribute("aria-label") ?? "").slice(5, -3),
      ),
    );

test("a post moved in an order someone else has since changed is refused and their order is shown", async ({
  page,
  env,
  gamma,
}) => {
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.getByRole("link", { name: "Posts", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Posts" })).toBeVisible();
  const { posts } = await rpcJson<Posts>(
    page,
    gamma.url,
    "PostService/ListPosts",
  );
  const names = posts.map((post) => post.enName);
  expect(names.length).toBeGreaterThan(2);
  await expect.poll(() => shownOrder(page)).toEqual(names);

  const theirs = [...posts].reverse();
  await rpcJson(page, gamma.url, "PostService/SetPostOrder", {
    ids: theirs.map((post) => post.id),
  });

  await page
    .getByRole("button", { name: `Move ${names[0]} down`, exact: true })
    .click();
  await expect(
    page.getByText("The posts have changed. Reload the page and try again."),
  ).toBeVisible();
  await expect
    .poll(() => shownOrder(page))
    .toEqual(theirs.map((post) => post.enName));
  const stored = () =>
    sql(
      env.postgres,
      "SELECT string_agg(post_id::text, ',' ORDER BY post_order) FROM g_post",
    );
  expect(await stored()).toBe(theirs.map((post) => post.id).join(","));

  const [first, second, ...rest] = theirs;
  await page
    .getByRole("button", { name: `Move ${first?.enName} down`, exact: true })
    .click();
  const mine = [second, first, ...rest];
  await expect
    .poll(() => shownOrder(page))
    .toEqual(mine.map((post) => post?.enName));
  await expect.poll(stored).toBe(mine.map((post) => post?.id).join(","));
});
