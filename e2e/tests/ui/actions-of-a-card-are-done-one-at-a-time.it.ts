import type { Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { holdCalls } from "../../helpers/hold-calls";
import { rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";

const onePixelPng = {
  name: "avatar.png",
  mimeType: "image/png",
  buffer: Buffer.from(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    "base64",
  ),
};

async function settle(page: Page): Promise<void> {
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
}

async function signInAsAdmin(
  page: Page,
  gamma: Parameters<typeof adminCredentials>[0],
) {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
}

test("a group image can't be uploaded while it is being removed", async ({
  page,
  gamma,
}) => {
  await signInAsAdmin(page, gamma);
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const card = articleByHeading(page, "Group avatar");
  const choose = card.getByLabel("Choose a new avatar", { exact: true });
  const upload = card.getByRole("button", {
    name: "Upload avatar",
    exact: true,
  });
  const remove = card.getByRole("button", {
    name: "Remove avatar",
    exact: true,
  });
  await choose.setInputFiles(onePixelPng);
  await upload.click();
  await expect(remove).toBeVisible();

  await choose.setInputFiles(onePixelPng);
  await expect(upload).toBeEnabled();
  const release = await holdCalls(page, "GroupsService/RemoveGroupImage");
  await remove.click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: "Remove", exact: true })
    .click();

  await expect(upload).toBeDisabled();
  await expect(choose).toBeDisabled();
  await expect(remove).toBeDisabled();

  release();
  await expect(remove).toHaveCount(0);
  await expect(upload).toBeEnabled();
});

test("an api key's settings stay disabled until the page has loaded what was saved", async ({
  page,
  gamma,
}) => {
  await signInAsAdmin(page, gamma);
  const { credentials } = await rpcJson<{ credentials: { apiKeyId: string } }>(
    page,
    gamma.url,
    "ApiKeysService/CreateApiKey",
    {
      prettyName: uniqueLabel("E2E key").slice(0, 25),
      svDescription: "E2E",
      enDescription: "E2E",
      keyType: "INFO",
    },
  );
  await page.goto(`${gamma.url}/api-keys/${credentials.apiKeyId}`);
  const card = articleByHeading(page, "Directory super-group types");
  await card.getByRole("button", { name: "Add type", exact: true }).click();
  const type = card.getByRole("combobox", {
    name: "Super group type",
    exact: true,
  });
  const save = card.getByRole("button", { name: "Save", exact: true });

  const release = await holdCalls(page, "ApiKeysService/GetApiKey");
  const [saved] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".ApiKeysService/SetApiKeyDirectorySettings"),
    ),
    save.click(),
  ]);
  expect(saved.ok()).toBe(true);
  await expect(page.getByText("Directory settings saved")).toBeVisible();
  await settle(page);
  await expect(type).toBeDisabled();
  await expect(save).toBeDisabled();
  await expect(
    card.getByRole("button", { name: "Add type", exact: true }),
  ).toBeDisabled();

  release();
  await expect(type).toBeEnabled();
  await expect(save).toBeEnabled();
});

test("a deleted group's Delete stays disabled until the page has left", async ({
  page,
  gamma,
}) => {
  await signInAsAdmin(page, gamma);
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const card = articleByHeading(page, "Group details");
  const remove = card.getByRole("button", { name: "Delete", exact: true });

  const release = await holdCalls(page, "GroupsService/GetGroupsOverview");
  await remove.click();
  const [deleted] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/DeleteGroup"),
    ),
    page
      .getByRole("alertdialog")
      .getByRole("button", { name: "Delete", exact: true })
      .click(),
  ]);
  expect(deleted.ok()).toBe(true);
  await settle(page);
  await expect(remove).toBeDisabled();
  await expect(
    card.getByRole("button", { name: "Edit", exact: true }),
  ).toBeDisabled();

  release();
  await page.waitForURL((url) => url.pathname === "/groups");
});

test("a user who leaves while a group is deleted isn't taken back to the list of groups", async ({
  page,
  gamma,
}) => {
  await signInAsAdmin(page, gamma);
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  const release = await holdCalls(page, "GroupsService/DeleteGroup");
  await articleByHeading(page, "Group details")
    .getByRole("button", { name: "Delete", exact: true })
    .click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: "Delete", exact: true })
    .click();

  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.waitForURL((url) => url.pathname === "/");
  const deleted = page.waitForResponse((response) =>
    response.url().endsWith(".GroupsService/DeleteGroup"),
  );
  const listed = page.waitForResponse((response) =>
    response.url().endsWith(".GroupsService/GetGroupsOverview"),
  );
  release();
  expect((await deleted).ok()).toBe(true);
  await listed;
  await settle(page);
  expect(new URL(page.url()).pathname).toBe("/");
});
