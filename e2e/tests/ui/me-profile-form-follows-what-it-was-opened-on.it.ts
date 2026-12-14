import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { articleByHeading } from "../../helpers/a11y";
import { login } from "../../helpers/auth";
import { uploadAvatar } from "../../helpers/avatar";
import { adminCredentials } from "../../helpers/gamma";
import { rpcJson } from "../../helpers/rpc";
import { sql } from "../../helpers/sql";
import { uniqueCid } from "../../helpers/strings";

const stale =
  "This item was modified by someone else while you were editing it. Reload the page to get the latest version, then apply your changes again.";

test("a profile form opened before a new avatar is saved, and search finds the new nick at once", async ({
  page,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const search = page.getByRole("combobox", { name: "Search everywhere" });
  await page.keyboard.press("ControlOrMeta+k");
  await search.fill("Halpert");
  await expect(
    page.getByRole("option", { name: /Big Tuna/ }).first(),
  ).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(search).toBeHidden();

  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await expect(page.getByText("Editing your information")).toBeVisible();
  const nick = uniqueCid("nick");
  await page.getByLabel("Nick", { exact: true }).fill(nick);
  await uploadAvatar(page);
  await expect(page.getByLabel("Nick", { exact: true })).toHaveValue(nick);

  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(
    page.getByText("You have successfully edited your information"),
  ).toBeVisible();
  await expect(articleByHeading(page, "Your information")).toContainText(nick);
  expect(
    await sql(
      env.postgres,
      `SELECT u.nick||'|'||(a.avatar_uri IS NOT NULL) FROM g_user u
       LEFT JOIN g_user_avatar_uri a USING (user_id) WHERE u.cid='jhalpert'`,
    ),
  ).toBe(`${nick}|true`);

  await page.keyboard.press("ControlOrMeta+k");
  await search.fill("Halpert");
  await expect(
    page.getByRole("option", { name: new RegExp(nick) }).first(),
  ).toBeVisible();
  await expect(page.getByRole("option", { name: /Big Tuna/ })).toHaveCount(0);
});

test("a profile form opened before an administrator corrected the name is refused", async ({
  page,
  browser,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await expect(page.getByText("Editing your information")).toBeVisible();
  await page.getByLabel("Nick", { exact: true }).fill("Mine");
  await uploadAvatar(page);

  const [id, email, acceptanceYear] = (
    await sql(
      env.postgres,
      "SELECT user_id||'|'||email||'|'||acceptance_year FROM g_user WHERE cid='jhalpert'",
    )
  ).split("|");
  const other = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const admin = await other.newPage();
    await login(
      admin,
      gamma.url,
      adminCredentials(gamma).cid,
      adminCredentials(gamma).password,
      "admin",
    );
    await rpcJson(admin, gamma.url, "PeopleService/UpdateUser", {
      id,
      nick: "Corrected",
      firstName: "James",
      lastName: "Halpert",
      email,
      acceptanceYear: Number(acceptanceYear),
      language: "EN",
    });
  } finally {
    await other.close();
  }

  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByText(stale)).toBeVisible();
  expect(
    await sql(
      env.postgres,
      "SELECT nick||'|'||first_name FROM g_user WHERE cid='jhalpert'",
    ),
  ).toBe("Corrected|James");
});
