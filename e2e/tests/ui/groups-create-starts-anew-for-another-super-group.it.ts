import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

// The new group form starts as the next group of the super group it is opened for. Opening it for
// another super group while it is open, such as with "New group in ..." in the search, starts it
// anew for that one.

const DIGIT_ID = "aed27030-ad90-4526-855c-1e909b1dcecb";
const STYRIT_ID = "2157ee72-04cd-4029-8d57-77142d3ef5fa";

async function openFor(page: Page, url: string) {
  await page.goto(url);
  await expect(
    page.getByRole("heading", { name: "Create group", exact: true }),
  ).toBeVisible();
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

  // What the form starts as for styrIT.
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
