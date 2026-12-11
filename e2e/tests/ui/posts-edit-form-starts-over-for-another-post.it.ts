import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";

test("going from one post's edit form to another post never saves the first post's values onto the second", async ({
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

  async function createPost(name: string): Promise<string> {
    await page.goto(`${gamma.url}/posts/create`, { timeout: 30000 });
    await page.getByLabel("Swedish name", { exact: true }).fill(name);
    await page.getByLabel("English name", { exact: true }).fill(name);
    await page
      .getByLabel("Email prefix", { exact: true })
      .fill(uniqueCid("ep"));
    await Promise.all([
      page.waitForURL(/\/posts\/[0-9a-f-]{36}$/, { timeout: 15000 }),
      page.getByRole("button", { name: "Create" }).click(),
    ]);
    return page.url();
  }

  const first = uniqueLabel("E2E First Post");
  const second = uniqueLabel("E2E Second Post");
  const firstUrl = await createPost(first);
  const secondUrl = await createPost(second);

  await page.goto(firstUrl);
  await page.getByRole("button", { name: "Edit post" }).click();
  const edited = uniqueLabel("E2E Edited First Post");
  await page.getByLabel("English name", { exact: true }).fill(edited);

  // Straight to the other post, with search, while the form is still open.
  await page.keyboard.press("ControlOrMeta+k");
  await page.getByRole("combobox", { name: "Search everywhere" }).fill(second);
  await page
    .getByRole("option", { name: new RegExp(second) })
    .first()
    .click();
  await page.waitForURL(secondUrl);

  await expect(
    page.getByRole("heading", { level: 2, name: second, exact: true }),
  ).toBeVisible();
  // The other post's page starts over, without the first post's form.
  await expect(page.getByRole("button", { name: "Edit post" })).toBeVisible();
  await expect(page.getByLabel("English name", { exact: true })).toBeHidden();

  // And editing it starts from its own values.
  await page.getByRole("button", { name: "Edit post" }).click();
  await expect(page.getByLabel("English name", { exact: true })).toHaveValue(
    second,
  );
  await page.getByRole("button", { name: "Cancel" }).click();

  await page.goto(secondUrl);
  await expect(
    page.getByRole("heading", { level: 2, name: second, exact: true }),
  ).toBeVisible();
  await page.goto(firstUrl);
  await expect(
    page.getByRole("heading", { level: 2, name: first, exact: true }),
  ).toBeVisible();
});
