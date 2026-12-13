import type { Locator } from "@playwright/test";
import { articleByHeading } from "../../helpers/a11y";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { sql } from "../../helpers/sql";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

const group = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const chairman = "7bb1db15-730d-4864-bfc3-99abe7c0ccf8";
const deputy = "524db9a7-e8be-403e-a07c-a41803ea5ee7";
const secondPost = `INSERT INTO g_membership (created_at,user_id,group_id,post_id,unofficial_post_name)
 SELECT now(),user_id,'${group}','${deputy}','Deputy boss' FROM g_user WHERE cid='jhalpert'`;

async function expectBothPosts(row: Locator) {
  await expect(row).toHaveCount(1);
  await expect(
    row.getByRole("link", { name: "Chairman", exact: true }),
  ).toHaveAttribute("href", "/posts/" + chairman);
  await expect(
    row.getByRole("link", { name: "Vice-chairman", exact: true }),
  ).toHaveAttribute("href", "/posts/" + deputy);
  await expect(row).toContainText("root");
  await expect(row).toContainText("Deputy boss");
}

test("a member with two posts appears once per group in the roster, yearbook and profile", async ({
  page,
  env,
  gamma,
}) => {
  await sql(
    env.postgres,
    `${secondPost}; UPDATE g_user SET nick='Big Tuna' WHERE cid='dschrute'`,
  );
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.setViewportSize({ width: 320, height: 800 });
  await page.goto(gamma.url + "/groups/" + group);
  const roster = page.getByRole("region", { name: "Members", exact: true });
  await expect(roster.getByRole("listitem")).toHaveCount(3);
  await expect(
    roster.getByRole("link", { name: "Big Tuna", exact: true }),
  ).toHaveCount(2);
  await expectBothPosts(
    roster.getByRole("listitem").filter({ hasText: "Jim Halpert" }),
  );
  await expect(
    roster.getByRole("listitem").filter({ hasText: "Dwight Schrute" }),
  ).not.toContainText("Deputy boss");
  await page.getByRole("link", { name: /All years/ }).click();
  const term = page.getByRole("region", { name: "digIT 25", exact: true });
  await expect(term.getByText("3 members", { exact: true })).toBeVisible();
  await expect(term.getByRole("listitem")).toHaveCount(3);
  const person = term.getByRole("listitem").filter({ hasText: "Jim Halpert" });
  await expectBothPosts(person);
  await person.getByRole("link", { name: "Big Tuna", exact: true }).click();
  const groups = page.getByRole("list", { name: "Big Tuna's groups" });
  const membership = groups
    .getByRole("listitem")
    .filter({ has: page.getByRole("link", { name: "digIT 25", exact: true }) });
  await expectBothPosts(membership);
  await membership
    .getByRole("link", { name: "Vice-chairman", exact: true })
    .click();
  await expect(page).toHaveURL(gamma.url + "/posts/" + deputy);
});

test("one home entry keeps both post names independently editable", async ({
  page,
  env,
  gamma,
}) => {
  await sql(env.postgres, secondPost);
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const membership = articleByHeading(page, "Your groups")
    .getByRole("listitem")
    .filter({ has: page.getByRole("link", { name: "digIT 25", exact: true }) });
  await expect(membership).toHaveCount(1);
  const primary = membership.getByLabel(
    "Your own name for Chairman in digIT 25",
  );
  const secondary = membership.getByLabel(
    "Your own name for Vice-chairman in digIT 25",
  );
  await expect(primary).toHaveValue("root");
  await expect(secondary).toHaveValue("Deputy boss");
  await primary.fill("Unsaved chair");
  await secondary.fill("Second in command");
  await secondary.press("Enter");
  await expect(
    page.getByText("Saved your own name for Vice-chairman"),
  ).toBeVisible();
  await expect(primary).toHaveValue("Unsaved chair");
  await page.reload();
  await expect(primary).toHaveValue("root");
  await expect(secondary).toHaveValue("Second in command");
});

test("an administrator sees a member once and can remove just one of their posts", async ({
  page,
  env,
  gamma,
}) => {
  await sql(env.postgres, secondPost);
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.goto(gamma.url + "/groups/" + group);
  const details = articleByHeading(page, "Group details");
  const person = details.getByRole("listitem").filter({ hasText: "Big Tuna" });
  await expect(person).toHaveCount(1);
  await expect(person).toContainText("root");
  await expect(person).toContainText("Deputy boss");
  await details.getByRole("button", { name: "Edit", exact: true }).click();
  const editor = articleByHeading(page, "Edit group details");
  const member = editor.getByRole("group", { name: "Big Tuna", exact: true });
  await expect(member).toHaveCount(1);
  await expect(member.getByLabel("Post", { exact: true })).toHaveCount(2);
  await member
    .getByRole("button", { name: "Delete Vice-chairman for Big Tuna" })
    .click();
  await editor.getByRole("button", { name: "Save", exact: true }).click();
  await expect(person).toHaveCount(1);
  await expect(person).toContainText("root");
  await expect(person).not.toContainText("Deputy boss");
  expect(
    await sql(
      env.postgres,
      `SELECT m.post_id FROM g_membership m JOIN g_user u USING(user_id)
  WHERE u.cid='jhalpert' AND m.group_id='${group}'`,
    ),
  ).toBe(chairman);
});
