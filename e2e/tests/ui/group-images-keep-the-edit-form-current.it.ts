import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";

// Changing a group's avatar or banner gives the group a new version, which makes an edit of the
// group started before it stale. An admin's own change of an image on the page where they edit the
// group changes nothing the edit holds, so their edit is saved.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";

// A valid 1x1 PNG.
const onePixelPng = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

test("an admin who changes the group's images while editing it saves the edit", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  const edit = articleByHeading(page, "Edit group details");
  await expect(edit).toBeVisible();

  // The admin uploads an avatar, then removes the banner they uploaded too.
  for (const kind of ["avatar", "banner"]) {
    await page
      .getByLabel(`Choose a new ${kind}`, { exact: true })
      .setInputFiles({
        name: `${kind}.png`,
        mimeType: "image/png",
        buffer: onePixelPng,
      });
    const [uploaded] = await Promise.all([
      page.waitForResponse((response) =>
        response.url().endsWith(".GroupsService/SetGroupImage"),
      ),
      page.getByRole("button", { name: `Upload ${kind}`, exact: true }).click(),
    ]);
    expect(uploaded.ok()).toBe(true);
  }
  await page
    .getByRole("button", { name: "Remove banner", exact: true })
    .click();
  const [removed] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/RemoveGroupImage"),
    ),
    page
      .getByRole("alertdialog")
      .getByRole("button", { name: "Remove", exact: true })
      .click(),
  ]);
  expect(removed.ok()).toBe(true);

  const prettyName = edit.getByLabel("Pretty name", { exact: true });
  await prettyName.fill("digIT Images");
  const [saved] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateGroup"),
    ),
    edit.getByRole("button", { name: "Save", exact: true }).click(),
  ]);
  expect(saved.status()).toBe(200);
  await expect(articleByHeading(page, "Group details")).toContainText(
    "digIT Images",
  );
});
