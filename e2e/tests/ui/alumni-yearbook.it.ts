import { defined } from "../../helpers/defined";
import { sql } from "../../helpers/sql";
import type { Page } from "@playwright/test";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { rpc, rpcErrorCode, rpcJson } from "../../helpers/rpc";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

const current = "aed27030-ad90-4526-855c-1e909b1dcecb";
const alumni = "364a359a-f9eb-4d81-bb99-25cc5adf176d";
const previous = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const update = "SuperGroupsService/UpdateSuperGroup";
const suggestions = "SuperGroupsService/ListAlumniLinks";
const review = "SuperGroupsService/ReviewAlumniSuggestion";
const fields = { name: "didit", prettyName: "didIT", type: "alumni" };

interface Edition {
  groups: { id: string; yearStart: number }[];
  alumni?: {
    superGroup: { id: string; prettyName: string };
    groups: { id: string; yearStart: number }[];
  }[];
  alumniOf?: { id: string; prettyName: string };
  admin?: { version: number };
}

function edition(page: Page, url: string, id: string) {
  return rpcJson<Edition>(page, url, "SuperGroupsService/GetSuperGroup", {
    id,
  });
}

async function approve(page: Page, url: string) {
  await page.goto(url + "/groups");
  await page.getByRole("link", { name: "Alumni links", exact: true }).click();
  const match = page.getByRole("article", { name: "didIT", exact: true });
  await match.getByRole("button", { name: "Connect", exact: true }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: "Connect yearbooks", exact: true })
    .click();
  await expect(
    page
      .getByRole("region", { name: "Linked yearbooks" })
      .getByRole("link", { name: "didIT", exact: true }),
  ).toBeVisible();
}

test("a student can go directly from a current committee to last year’s roster and back", async ({
  page,
  gamma,
  browser,
}) => {
  await page.setViewportSize({ width: 320, height: 700 });
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  const main = page.getByRole("main");
  await page.goto(gamma.url + "/groups");
  await expect(main.getByRole("link", { name: "Alumni links" })).toHaveCount(0);
  expect(await rpcErrorCode(await rpc(page, gamma.url, suggestions))).toBe(
    "permission_denied",
  );
  expect(
    await rpcErrorCode(
      await rpc(page, gamma.url, review, {
        alumniId: alumni,
        currentId: current,
        decision: "ALUMNI_DECISION_CONNECT",
      }),
    ),
  ).toBe("permission_denied");
  expect((await edition(page, gamma.url, current)).alumni ?? []).toHaveLength(
    0,
  );
  const admin = adminCredentials(gamma);
  const approval = await browser.newPage({ ignoreHTTPSErrors: true });
  try {
    await login(approval, gamma.url, admin.cid, admin.password, "admin");
    await approve(approval, gamma.url);
  } finally {
    await approval.close();
  }
  await page.goto(gamma.url + "/super-groups/" + current);
  const data = await edition(page, gamma.url, current);
  expect(data.admin).toBeUndefined();
  await expect(main.getByText("Technical details")).toHaveCount(0);
  await expect(main.getByText(current, { exact: true })).toHaveCount(0);
  await expect(
    main.getByRole("button", { name: /Copy .*group id/i }),
  ).toHaveCount(0);
  expect(data.groups).toHaveLength(1);
  expect(data.alumni).toMatchObject([
    {
      superGroup: { id: alumni, prettyName: "didIT" },
      groups: [{ id: previous }],
    },
  ]);
  const dates = main
    .getByRole("navigation", { name: "Jump to year" })
    .getByRole("link");
  await expect(dates).toHaveText([
    String(data.groups[0]?.yearStart),
    String(data.alumni?.[0]?.groups[0]?.yearStart),
  ]);
  const years = main.getByRole("region");
  await expect(years.first()).toContainText("Angela Martin");
  await expect(years.first()).not.toContainText("Jim Halpert");
  await dates.last().click();
  await expect(page).toHaveURL(new RegExp("#g-" + previous + "$"));
  await expect(years.last().getByText("Jim Halpert")).toBeInViewport();
  await expect(years.last()).not.toContainText("Angela Martin");
  await expect(main).not.toContainText("@example.org");
  await main.getByRole("link", { name: "didIT", exact: true }).click();
  await expect(
    main.getByRole("heading", { name: "didIT", exact: true }),
  ).toBeVisible();
  await expect(main.getByRole("region")).toHaveCount(1);
  await expect(main.getByRole("button", { name: "Edit" })).toHaveCount(0);
  await main.getByRole("link", { name: "digIT", exact: true }).click();
  await expect(
    main.getByRole("heading", { name: "digIT", exact: true }),
  ).toBeVisible();
  await expect(main.getByRole("region")).toHaveCount(2);
  const forbidden = await rpc(page, gamma.url, update, {
    id: alumni,
    version: 1,
    superGroup: { ...fields, alumniOf: "" },
  });
  expect(await rpcErrorCode(forbidden)).toBe("permission_denied");
  expect((await edition(page, gamma.url, alumni)).alumniOf?.id).toBe(current);
});

test("admins can correct alumni links and existing clients can omit the link field", async ({
  page,
  gamma,
}) => {
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  const url = gamma.url;
  const prior = await edition(page, url, current);
  await approve(page, url);
  const retype = await rpc(page, url, update, {
    id: current,
    version: prior.admin?.version,
    superGroup: { name: "digit", prettyName: "digIT", type: "alumni" },
  });
  expect(await rpcErrorCode(retype)).toBe("aborted");
  const before = await edition(page, url, alumni);
  const saved = {
    id: alumni,
    version: before.admin?.version,
    superGroup: fields,
  };
  for (const id of [
    alumni,
    "30c2ee3b-b761-46d0-9029-215a9b484f7a",
    "4b61b1a7-2348-4656-889a-9264fac3ac51",
  ]) {
    const rejected = await rpc(page, url, update, {
      ...saved,
      superGroup: { ...fields, alumniOf: id },
    });
    expect(await rpcErrorCode(rejected)).toBe("invalid_argument");
  }
  await rpcJson(page, url, update, saved);
  expect((await edition(page, url, alumni)).alumniOf?.id).toBe(current);
  await page.goto(url + "/super-groups/" + alumni);
  const main = page.getByRole("main");
  const edit = main.getByRole("button", { name: "Edit", exact: true });
  const save = main.getByRole("button", { name: "Save", exact: true });
  const type = main.getByRole("combobox", { name: "Type", exact: true });
  const link = main.getByRole("combobox", { name: "Alumni of", exact: true });
  await edit.click();
  await expect(link).toBeEnabled();
  await expect(link).toHaveValue(current);
  await expect(
    link.getByRole("option", { name: "didIT", exact: true }),
  ).toHaveCount(0);
  await type.selectOption("committee");
  await expect(link).toHaveCount(0);
  await type.selectOption("alumni");
  await expect(link).toHaveValue(current);
  await link.selectOption("");
  await save.click();
  await expect(edit).toBeVisible();
  await expect(
    main.getByRole("link", { name: "digIT", exact: true }),
  ).toHaveCount(0);
  expect((await edition(page, url, current)).alumni ?? []).toHaveLength(0);
  await edit.click();
  await link.selectOption(current);
  await save.click();
  await expect(edit).toBeVisible();
  await main.getByRole("link", { name: "digIT", exact: true }).click();
  await expect(main.getByText("Jim Halpert", { exact: true })).toBeVisible();
  expect((await edition(page, url, current)).groups).toHaveLength(1);
  const stale = await rpc(page, url, update, {
    ...saved,
    superGroup: { ...fields, alumniOf: "" },
  });
  expect(await rpcErrorCode(stale)).toBe("aborted");
  expect((await edition(page, url, alumni)).alumniOf?.id).toBe(current);

  await page.goto(url + "/super-groups/" + alumni);
  await edit.click();
  await main
    .getByRole("textbox", { name: "English description", exact: true })
    .fill("Former members");
  const [unrelated] = await Promise.all([
    page.waitForRequest((request) => request.url().endsWith(update)),
    save.click(),
  ]);
  await expect(edit).toBeVisible();
  expect(unrelated.postDataBuffer()?.includes(current)).toBe(false);
  expect((await edition(page, url, alumni)).alumniOf?.id).toBe(current);

  await edit.click();
  await link.selectOption("");
  const [removal] = await Promise.all([
    page.waitForRequest((request) => request.url().endsWith(update)),
    save.click(),
  ]);
  await expect(edit).toBeVisible();
  expect(removal.postDataBuffer()?.includes("Former members")).toBe(true);
  expect((await edition(page, url, alumni)).alumniOf).toBeUndefined();
});

test("long yearbooks offer distinct, shareable jumps that focus the selected roster", async ({
  page,
  gamma,
  env,
}) => {
  await sql(
    env.postgres,
    `
    UPDATE g_super_group SET alumni_of='${current}' WHERE super_group_id='${alumni}';
    UPDATE g_group SET year_start=NULL,year_end=NULL,created_at='2026-09-01'
    WHERE super_group_id='${current}';
    INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,created_at,updated_at,version,year_start)
    SELECT md5('history'||n)::uuid,'history'||n,
      CASE n WHEN 2009 THEN 'Spring' WHEN 2010 THEN 'Autumn' ELSE 'digIT' END,
      '${alumni}',make_date(n,9,1),now(),1,greatest(n,2010)
    FROM generate_series(2009,2020) AS n;
  `,
  );
  await page.setViewportSize({ width: 320, height: 640 });
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  await page.goto(gamma.url + "/super-groups/" + current);
  const picker = page.getByRole("combobox", { name: "Choose a year" });
  const choices = picker.getByRole("option");
  await expect(choices).toHaveCount(15);
  await expect(choices.nth(1)).toHaveText("digIT");
  await expect(choices.nth(13)).toContainText("Autumn");
  await expect(choices.last()).toContainText("Spring");
  await expect(choices.filter({ hasText: /2010.*Spring/ })).toHaveCount(1);
  await expect(choices.filter({ hasText: /2010.*Autumn/ })).toHaveCount(1);
  const firstYear = await choices.nth(2).innerText();
  await picker.press("2");
  await expect(
    page.getByRole("region").filter({
      has: page.getByRole("heading", { name: firstYear, exact: true }),
    }),
  ).toBeFocused();
  const [id] = await picker.selectOption({ label: "2013" });
  const section = page
    .getByRole("region")
    .filter({ has: page.getByRole("heading", { name: "2013", exact: true }) });
  await expect(section).toBeFocused();
  await expect(section).toBeInViewport();
  await expect(page).toHaveURL((url) => url.hash.slice(1) === id);
  await page.reload();
  await expect(section).toBeInViewport();
  await picker.selectOption({ label: "2019" });
  await expect(
    page.getByRole("heading", { name: "2019", exact: true }),
  ).toBeInViewport();
  expect(
    await page.evaluate(
      () =>
        document.documentElement.scrollWidth -
        document.documentElement.offsetWidth,
    ),
  ).toBe(0);
});

test("a suggestion is optional, reversible and cannot be accepted from a stale review", async ({
  page,
  gamma,
  env,
}) => {
  const admin = adminCredentials(gamma);
  const url = gamma.url;
  await login(page, url, admin.cid, admin.password, "admin");
  const proposed = await rpcJson<{
    links: {
      alumni: { id: string; version: number };
      suggestion?: {
        current: { id: string; version: number };
        terms: number;
        names: string[];
      };
    }[];
  }>(page, url, suggestions);
  expect(proposed.links).toHaveLength(4);
  const match = defined(
    proposed.links.find((item) => item.alumni.id === alumni),
    "didIT",
  );
  const suggestion = defined(match.suggestion, "suggested group");
  expect(suggestion).toMatchObject({
    current: { id: current },
    terms: 1,
    names: ["digIT"],
  });
  const decision = {
    alumniId: alumni,
    version: match.alumni.version,
    currentId: current,
    currentVersion: suggestion.current.version,
  };
  expect(await rpcErrorCode(await rpc(page, url, review, decision))).toBe(
    "invalid_argument",
  );
  await page.goto(url + "/groups?type=alumni");
  const links = page.getByRole("link", { name: "Alumni links", exact: true });
  await expect(links).toHaveAccessibleDescription("4 suggested links");
  await links.click();
  const main = page.getByRole("main");
  const row = main.getByRole("article", { name: "didIT", exact: true });
  await expect(row).toContainText("1 past term");
  await expect(
    row.getByRole("link", { name: "digIT", exact: true }),
  ).toBeVisible();
  for (const width of [1440, 768, 390, 320]) {
    await page.setViewportSize({ width, height: 800 });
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
  await row.getByRole("button", { name: "Connect", exact: true }).click();
  const dialog = page.getByRole("alertdialog", {
    name: "Connect didIT to digIT?",
  });
  await expect(dialog.getByRole("button", { name: "Cancel" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(
    row.getByRole("button", { name: "Connect", exact: true }),
  ).toBeFocused();
  expect((await edition(page, url, alumni)).alumniOf).toBeUndefined();
  await row.getByRole("button", { name: "Keep separate" }).click();
  await expect(main.getByText("Separate groups (1)")).toBeVisible();
  await page.reload();
  await expect(row).toBeHidden();
  await main.getByText("Separate groups (1)").click();
  await expect(row).toBeVisible();
  expect((await edition(page, url, alumni)).alumniOf).toBeUndefined();
  expect(
    await rpcErrorCode(
      await rpc(page, url, review, {
        ...decision,
        decision: "ALUMNI_DECISION_CONNECT",
      }),
    ),
  ).toBe("aborted");
  expect(
    await sql(
      env.postgres,
      "SELECT count(*) FROM g_super_group WHERE alumni_of IS NOT NULL",
    ),
  ).toBe("0");
  await row.getByRole("button", { name: "Connect", exact: true }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: "Connect yearbooks", exact: true })
    .click();
  await expect(
    main.getByRole("region", { name: "Linked yearbooks" }),
  ).toContainText("didIT");
  await main.getByRole("link", { name: "Groups", exact: true }).click();
  await expect(
    main.getByRole("link", { name: "Alumni", exact: true }),
  ).toHaveAttribute("aria-current", "page");
  await expect(links).toHaveAccessibleDescription("3 suggested links");
  expect((await edition(page, url, alumni)).alumniOf?.id).toBe(current);
});
