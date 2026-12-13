import { sql } from "../../helpers/sql";
import type { Page } from "@playwright/test";
import { personWithText } from "../../helpers/a11y";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

async function fitsTheScreen(page: Page) {
  for (const width of [320, 390, 768, 1024, 1440]) {
    await page.setViewportSize({ width, height: 844 });
    await expect
      .poll(() =>
        page.evaluate(
          () =>
            document.documentElement.scrollWidth -
            document.documentElement.offsetWidth,
        ),
      )
      .toBe(0);
  }
  await page.setViewportSize({ width: 390, height: 844 });
}

test("a student can explore people by group, return to their results and browse yearbooks on a phone", async ({
  page,
  gamma,
}) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  const main = page.getByRole("main");
  await fitsTheScreen(page);
  await main.getByRole("link", { name: /Find people/ }).click();
  const search = main.getByRole("searchbox");
  const group = main.getByRole("combobox", { name: "Filter by current group" });
  const sort = main.getByRole("combobox", { name: "Sort people by" });
  await expect(group).toBeVisible();
  await fitsTheScreen(page);
  await group.selectOption({ label: "styrIT" });
  await sort.selectOption({ label: "By last name" });
  const results = main
    .getByRole("list", { name: "People" })
    .getByRole("listitem");
  await expect(results.first()).toContainText("Pam Beesly");
  await expect(personWithText(page, "kmalone")).toHaveCount(0);
  await search.fill("Jim");
  await expect(results).toHaveCount(1);
  await results.getByRole("link", { name: "Jim Halpert" }).click();
  await expect(
    main.getByRole("heading", { name: "Big Tuna", exact: true }),
  ).toBeVisible();
  await expect(main).not.toContainText("@example.org");
  await expect(main.getByText("Pam Beesly", { exact: true })).toBeVisible();
  await expect(main.getByRole("button", { name: "Edit user" })).toHaveCount(0);
  await fitsTheScreen(page);
  await main.getByRole("link", { name: "People", exact: true }).click();
  await expect(search).toHaveValue("Jim");
  await expect(group.getByRole("option", { selected: true })).toHaveText(
    "styrIT",
  );
  await expect(sort).toHaveValue("lastName");
  await main.getByRole("button", { name: "Clear people search" }).click();
  await expect(search).toBeFocused();
  await group.selectOption("");
  await search.fill("digit");
  await expect(personWithText(page, "kmalone")).toBeVisible();
  await search.fill("unknown@example.org");
  await expect(main.getByText("No one matches your search.")).toBeVisible();
  expect(decodeURIComponent(page.url())).not.toContain("@");
  await page
    .getByRole("navigation", { name: "Directory", exact: true })
    .getByRole("link", { name: "Groups" })
    .click();
  await main.getByRole("link", { name: "Committees", exact: true }).click();
  await main.getByRole("searchbox").fill("digit");
  await main.getByRole("link", { name: "digIT", exact: true }).click();
  await expect(
    main.getByRole("heading", { name: "digIT", exact: true }),
  ).toBeVisible();
  await expect(main.getByRole("heading", { name: /^20\d\d$/ })).toHaveCount(1);
  await fitsTheScreen(page);
  await main.getByRole("link", { name: "Groups", exact: true }).click();
  await expect(main.getByRole("searchbox")).toHaveValue("digit");
  await expect(
    main.getByRole("link", { name: "Committees", exact: true }),
  ).toHaveAttribute("aria-current", "page");
});

test("Back and Forward restore both group filters and their search results", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  await page.goto(gamma.url + "/groups?q=digit");
  const main = page.getByRole("main");
  const search = main.getByRole("searchbox");
  const digit = main.getByRole("link", { name: "digIT", exact: true });
  await expect(digit).toBeVisible();
  await main.getByRole("link", { name: "Committees", exact: true }).click();
  await expect(page).toHaveURL(
    (url) => url.searchParams.get("type") === "committee",
  );
  await search.fill("missing group");
  await expect(page).toHaveURL(
    (url) => url.searchParams.get("q") === "missing group",
  );
  await expect(digit).toHaveCount(0);
  await page.goBack();
  await expect(search).toHaveValue("digit");
  await expect(digit).toBeVisible();
  await page.goForward();
  await expect(search).toHaveValue("missing group");
  await expect(digit).toHaveCount(0);
});

test("cancel returns focus without deleting, and admins can review and undo a hidden change", async ({
  page,
  gamma,
}) => {
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.goto(gamma.url + "/users");
  await personWithText(page, "jhalpert")
    .getByRole("link", { name: "Jim Halpert" })
    .click();
  const trigger = page.getByRole("button", {
    name: "Delete user",
    exact: true,
  });
  const sent: string[] = [];
  page.on("request", (request) => {
    if (request.url().endsWith(".PeopleService/DeleteUser"))
      sent.push(request.url());
  });
  await trigger.click();
  const dialog = page.getByRole("alertdialog", { name: /Delete Jim/ });
  await expect(dialog.getByRole("button", { name: "Cancel" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(trigger).toBeFocused();
  expect(sent).toHaveLength(0);
  await page.goto(gamma.url + "/admins");
  const checkbox = page.getByRole("checkbox", { name: /Jim.*Halpert/ });
  await expect(checkbox).not.toBeChecked();
  await checkbox.check();
  const search = page.getByRole("searchbox");
  await search.fill("Dwight");
  await expect(checkbox).toBeHidden();
  await expect(page.getByText("1 unsaved change")).toBeVisible();
  await search.clear();
  await page
    .getByRole("combobox", { name: "Filter people" })
    .selectOption("changed");
  await expect(page.getByRole("checkbox")).toHaveCount(1);
  await expect(checkbox).toBeChecked();
  await page.getByRole("button", { name: "Undo changes" }).click();
  await expect(checkbox).not.toBeChecked();
  await expect(page.getByText("1 unsaved change")).toBeHidden();
});

test("large groups stay compact and searchable, even with long names", async ({
  page,
  gamma,
  env,
}) => {
  await sql(
    env.postgres,
    `
    INSERT INTO g_text (text_id, sv, en)
    SELECT md5('directory-test-text' || n)::uuid, '', '' FROM generate_series(1,30) AS n;
    INSERT INTO g_super_group (super_group_id,e_name,pretty_name,super_group_type_name,created_at,updated_at,description,version)
    SELECT md5('directory-test-parent' || n)::uuid,'society'||n,
      CASE n WHEN 1 THEN 'Interdisciplinary Software Engineering Society'
             WHEN 2 THEN 'Informationsteknologisektionensmottagning'
             WHEN 30 THEN 'Young Developers' ELSE 'Study group '||n END,
      s.super_group_type_name, now(), now(), md5('directory-test-text' || n)::uuid,1
    FROM generate_series(1,30) AS n CROSS JOIN g_super_group s WHERE s.super_group_id='aed27030-ad90-4526-855c-1e909b1dcecb';
    INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,created_at,updated_at,version,year_start)
    SELECT md5('directory-test-group' || n)::uuid,'society'||n||'group',s.pretty_name,s.super_group_id,now(),now(),1,2025
    FROM generate_series(1,30) AS n JOIN g_super_group s ON s.super_group_id=md5('directory-test-parent' || n)::uuid;
    INSERT INTO g_user (user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,created_at,updated_at)
    SELECT md5('directory-test-user' || n)::uuid, 'student'||chr(97+(n-1)/26)||chr(97+(n-1)%26),
       CASE WHEN n=30 THEN 'Ziggy' ELSE 'Member '||n END, 'Student','Example '||n,'student'||n||'@example.org','EN',2025,1,now(),now() FROM generate_series(1,30) AS n;
    INSERT INTO g_membership (created_at,user_id,group_id,post_id)
    SELECT now(),md5('directory-test-user1')::uuid, md5('directory-test-group' || n)::uuid,'844067b3-e95d-4a28-a586-7388f155b8fb' FROM generate_series(1,30) AS n;
    INSERT INTO g_membership (created_at,user_id,group_id,post_id)
    SELECT now(),md5('directory-test-user' || n)::uuid, md5('directory-test-group1')::uuid,'844067b3-e95d-4a28-a586-7388f155b8fb' FROM generate_series(2,30) AS n;`,
  );
  await page.setViewportSize({ width: 390, height: 844 });
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  await page.goto(gamma.url + "/users?q=student");
  const main = page.getByRole("main");
  const person = personWithText(page, "studentaa");
  const more = person.getByRole("button", { name: /Show all 30 groups/ });
  await expect(more).toBeVisible();
  expect((await person.boundingBox())?.height).toBeLessThan(140);
  await fitsTheScreen(page);
  await expect(
    person.getByRole("link", { name: "Young Developers" }),
  ).toHaveCount(0);
  await more.click();
  const dialog = page.getByRole("dialog", {
    name: "Student Example 1",
    exact: true,
  });
  await expect(dialog.getByRole("link")).toHaveCount(30);
  await dialog.getByRole("searchbox").fill("young");
  await expect(dialog.getByRole("link")).toHaveCount(1);
  await page.keyboard.press("Escape");
  await expect(more).toBeFocused();
  await main.getByRole("searchbox").fill("young");
  await expect(
    person.getByRole("link", { name: "Young Developers" }),
  ).toBeVisible();
  await person
    .getByRole("link", { name: "Student Example 1", exact: true })
    .click();
  const groups = main.getByRole("region", { name: "Groups", exact: true });
  const expand = groups.getByRole("button", { name: "Show all 30 groups" });
  const entries = groups
    .getByRole("list", { name: "Member 1's groups" })
    .getByRole("listitem");
  await expect(entries).toHaveCount(6);
  await expand.click();
  await expect(entries).toHaveCount(30);
  await fitsTheScreen(page);
  await groups.getByRole("button", { name: "Show fewer", exact: true }).click();
  await expect(entries).toHaveCount(6);
  await expect(expand).toBeVisible();
  await page.goto(gamma.url + "/groups");
  const groupName = "Interdisciplinary Software Engineering Society";
  await main.getByRole("searchbox").fill("interdisciplinary");
  const members = main.getByRole("button", { name: /Show all 30 members/ });
  await expect(members).toBeVisible();
  await fitsTheScreen(page);
  await members.click();
  const list = page.getByRole("dialog", { name: groupName });
  await expect(list.getByRole("link")).toHaveCount(30);
  await list.getByRole("searchbox").fill("ziggy");
  await list.getByRole("link", { name: "Ziggy" }).click();
  await expect(
    main.getByRole("heading", { name: "Ziggy", exact: true }),
  ).toBeVisible();
});
