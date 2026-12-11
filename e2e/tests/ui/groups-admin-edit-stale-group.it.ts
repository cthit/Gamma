import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";
import { articleByHeading, formValuesOf } from "../../helpers/a11y";
import { openCreateGroupForm } from "../../helpers/groups";
import { rpc, rpcErrorCode } from "../../helpers/rpc";

test("given a group edited in another tab when saving a stale edit then a conflict message is shown", async ({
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

  const name = uniqueCid("grp");
  const stalePrettyName = uniqueLabel("E2E Group Stale");
  const otherTabPrettyName = uniqueLabel("E2E Group Other Tab");

  await openCreateGroupForm(page, gamma.url);
  await page.getByLabel("Name", { exact: true }).fill(name);
  await page
    .getByLabel("Pretty name", { exact: true })
    .fill(uniqueLabel("E2E Group"));

  await Promise.all([
    page.waitForURL("**/groups/*", { timeout: 15000 }),
    page.getByRole("button", { name: "Create" }).click(),
  ]);
  await expect(
    page.getByRole("heading", { level: 2, name: "Group details", exact: true }),
  ).toBeVisible({ timeout: 10000 });

  const groupUrl = page.url();
  const groupId = new URL(groupUrl).pathname.split("/").pop() ?? "";
  expect(groupId).toMatch(/^[0-9a-f-]{36}$/);

  await page.getByRole("button", { name: "Edit" }).click();
  await expect(
    page.getByRole("heading", {
      level: 2,
      name: "Edit group details",
      exact: true,
    }),
  ).toBeVisible({ timeout: 10000 });
  await page.getByLabel("Pretty name", { exact: true }).fill(stalePrettyName);

  const otherTab = await page.context().newPage();
  await otherTab.goto(groupUrl, { timeout: 30000 });
  await otherTab.getByRole("button", { name: "Edit" }).click();
  await expect(
    otherTab.getByRole("heading", {
      level: 2,
      name: "Edit group details",
      exact: true,
    }),
  ).toBeVisible({ timeout: 10000 });
  await otherTab
    .getByLabel("Pretty name", { exact: true })
    .fill(otherTabPrettyName);
  await otherTab.getByRole("button", { name: "Save" }).click();
  await expect(articleByHeading(otherTab, "Group details")).toContainText(
    otherTabPrettyName,
    { timeout: 10000 },
  );
  await otherTab.close();

  const [staleResponse] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GroupsService/UpdateGroup"),
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);
  expect(staleResponse.status()).toBe(409);
  await expect(page.getByRole("alert")).toContainText(
    "modified by someone else",
    { timeout: 10000 },
  );
  expect(page.url()).toBe(groupUrl);
  await expect(page.getByText("Internal Server Error")).toHaveCount(0);

  // Gamma itself refuses the version the form was loaded with, whatever sends it.
  const formValues = await formValuesOf(
    page.getByLabel("Name", { exact: true }),
  );
  const formValue = (field: string) => (formValues[field] ?? "").trim();
  const staleCall = await rpc(page, gamma.url, "GroupsService/UpdateGroup", {
    id: groupId,
    version: Number(formValue("version")),
    group: {
      name: formValue("name"),
      prettyName: stalePrettyName,
      yearKind: "YEAR_KIND_NONE",
      superGroupId: formValue("superGroupId"),
    },
  });
  expect(staleCall.status()).toBe(409);
  expect(await rpcErrorCode(staleCall)).toBe("aborted");
  expect(await staleCall.text()).toContain("modified by someone else");

  await page.reload();
  await expect(articleByHeading(page, "Group details")).toContainText(
    otherTabPrettyName,
    { timeout: 10000 },
  );
  await expect(articleByHeading(page, "Group details")).not.toContainText(
    stalePrettyName,
  );
});
