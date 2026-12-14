import { articleByHeading } from "../../helpers/a11y";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { uniqueLabel } from "../../helpers/strings";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

const group = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const chairman = "7bb1db15-730d-4864-bfc3-99abe7c0ccf8";

test("a group form and a post page that were already opened show what was changed on another screen", async ({
  page,
  gamma,
}) => {
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.goto(gamma.url + "/groups/" + group);
  let loads = 0;
  page.on("load", () => loads++);

  const details = articleByHeading(page, "Group details");
  const editor = articleByHeading(page, "Edit group details");
  const member = editor.getByRole("group", { name: "Big Tuna", exact: true });
  const postName = uniqueLabel("E2E Later Post");
  await details.getByRole("button", { name: "Edit", exact: true }).click();
  await expect(
    member
      .getByLabel("Post", { exact: true })
      .getByRole("option", { name: "Chairman", exact: true }),
  ).toHaveCount(1);
  await expect(
    member
      .getByLabel("Post", { exact: true })
      .getByRole("option", { name: postName, exact: true }),
  ).toHaveCount(0);
  await editor.getByRole("button", { name: "Cancel", exact: true }).click();

  await page
    .getByRole("region", { name: "Members", exact: true })
    .getByRole("listitem")
    .filter({ hasText: "Big Tuna" })
    .getByRole("link", { name: "Chairman", exact: true })
    .click();
  await expect(page).toHaveURL(gamma.url + "/posts/" + chairman);
  const holders = page
    .getByRole("list", { name: "Who has been Chairman" })
    .getByRole("listitem")
    .filter({ has: page.getByRole("link", { name: "didIT", exact: true }) });
  await expect(
    holders.getByRole("link", { name: "Big Tuna", exact: true }),
  ).toHaveCount(1);

  await page.getByRole("link", { name: "Posts", exact: true }).first().click();
  await expect(page).toHaveURL(gamma.url + "/posts");
  await page.getByRole("link", { name: "Create posts" }).click();
  await page.getByLabel("Swedish name", { exact: true }).fill(postName);
  await page.getByLabel("English name", { exact: true }).fill(postName);
  await page.getByRole("button", { name: "Create", exact: true }).click();
  await expect(
    page.getByRole("heading", { level: 2, name: postName, exact: true }),
  ).toBeVisible();

  await page.getByRole("link", { name: "Posts", exact: true }).first().click();
  await page.getByRole("link", { name: "Chairman", exact: true }).click();
  await holders.getByRole("link", { name: "Big Tuna", exact: true }).click();
  await page
    .getByRole("list", { name: "Big Tuna's groups" })
    .getByRole("link", { name: "digIT 25", exact: true })
    .click();
  await page
    .getByRole("region", { name: "digIT 25", exact: true })
    .getByRole("link", { name: "Edit group", exact: true })
    .click();
  await expect(page).toHaveURL(gamma.url + "/groups/" + group);

  await details.getByRole("button", { name: "Edit", exact: true }).click();
  await expect(
    member
      .getByLabel("Post", { exact: true })
      .getByRole("option", { name: postName, exact: true }),
  ).toHaveCount(1);
  await member
    .getByRole("button", { name: "Delete Big Tuna", exact: true })
    .click();
  await editor.getByRole("button", { name: "Save", exact: true }).click();
  await expect(
    details.getByRole("listitem").filter({ hasText: "Big Tuna" }),
  ).toHaveCount(0);

  await page.getByRole("link", { name: "Posts", exact: true }).first().click();
  await page.getByRole("link", { name: "Chairman", exact: true }).click();
  await expect(page).toHaveURL(gamma.url + "/posts/" + chairman);
  await expect(
    holders.getByRole("link", { name: "Big Tuna", exact: true }),
  ).toHaveCount(0);
  expect(loads).toBe(0);
});
