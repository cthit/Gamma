import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { holdCalls } from "../../helpers/hold-calls";
import { sql } from "../../helpers/sql";

const DIGIT_ID = "aed27030-ad90-4526-855c-1e909b1dcecb";
const STYRIT_ID = "2157ee72-04cd-4029-8d57-77142d3ef5fa";

async function openFor(page: Page, url: string) {
  await page.goto(url);
  await expect(
    page.getByRole("heading", { name: "Create group", exact: true }),
  ).toBeVisible();
}

for (const timing of ["before", "after"]) {
  test(`going Back ${timing} group details load suggests the next unused year for the same super group`, async ({
    page,
    gamma,
    env,
  }) => {
    await login(
      page,
      gamma.url,
      gamma.adminCid ?? "",
      gamma.adminPassword ?? "",
      "admin",
    );
    expect(
      await sql(
        env.postgres,
        `UPDATE g_group SET e_name='digit-2001', year_start=2001, year_end=NULL WHERE super_group_id='${DIGIT_ID}'`,
      ),
    ).toBe("UPDATE 1");
    await openFor(page, `${gamma.url}/groups/create?superGroup=${DIGIT_ID}`);
    const name = page.getByLabel("Name", { exact: true });
    const year = page.getByLabel("First year", { exact: true });
    const first = Number(await year.inputValue());
    await expect(name).toHaveValue(`digit-${first}`);
    const create = page.getByRole("button", { name: "Create" });
    if (timing === "before") {
      const release = await holdCalls(page, "GroupsService/GetGroup");
      try {
        await Promise.all([
          page.waitForRequest((request) =>
            request.url().endsWith(".GroupsService/GetGroup"),
          ),
          create.click(),
        ]);
        await page.goBack();
      } finally {
        release();
      }
    } else {
      await create.click();
      await expect(
        page.getByRole("heading", { name: "Group details", exact: true }),
      ).toBeVisible();
      await page.goBack();
    }
    await expect(name).toHaveValue(`digit-${first + 1}`);
    await expect(year).toHaveValue(String(first + 1));
  });
}

test("the new group form opened for another super group from the search starts as that super group's next group", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );
  const superGroup = page.getByRole("combobox", {
    name: "Super group",
    exact: true,
  });
  const prettyName = page.getByLabel("Pretty name", { exact: true });
  const name = page.getByLabel("Name", { exact: true });

  await openFor(page, `${gamma.url}/groups/create?superGroup=${STYRIT_ID}`);
  await expect(superGroup).toHaveValue(STYRIT_ID);
  const styritName = await name.inputValue();
  const styritPrettyName = await prettyName.inputValue();

  await openFor(page, `${gamma.url}/groups/create?superGroup=${DIGIT_ID}`);
  await expect(superGroup).toHaveValue(DIGIT_ID);
  await expect(prettyName).not.toHaveValue(styritPrettyName);
  await prettyName.fill("Typed for digIT");

  await page.keyboard.press("ControlOrMeta+k");
  await page
    .getByRole("combobox", { name: "Search everywhere" })
    .fill("New group in styrIT");
  await page
    .getByRole("option", { name: /New group in styrIT/ })
    .first()
    .click();
  await expect(page).toHaveURL(
    (url) => url.searchParams.get("superGroup") === STYRIT_ID,
  );

  await expect(superGroup).toHaveValue(STYRIT_ID);
  await expect(name).toHaveValue(styritName);
  await expect(prettyName).toHaveValue(styritPrettyName);
});
