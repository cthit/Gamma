import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueCid } from "../../helpers/strings";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { sql } from "../../helpers/sql";

test("given an admin user when editing another user then updated details are shown", async ({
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

  const updatedNick = uniqueCid("nick");
  const updatedFirstName = uniqueCid("first");

  await page.goto(`${gamma.url}/users`, { timeout: 30000 });
  await personWithText(page, "jhalpert").getByRole("link").first().click();

  await expect(page.getByText("User details")).toBeVisible({
    timeout: 10000,
  });

  await page.getByRole("button", { name: "Edit user" }).click();
  await page.getByLabel("Nick", { exact: true }).fill(updatedNick);
  await page.getByLabel("First name", { exact: true }).fill(updatedFirstName);

  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.request().method() === "POST" &&
        response.url().endsWith("/rpc/gamma.web.v1.PeopleService/UpdateUser") &&
        response.status() >= 200 &&
        response.status() < 400,
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);

  await expect(page.getByText("User updated")).toBeVisible({
    timeout: 10000,
  });
  await expect(articleByHeading(page, "User details")).toContainText(
    updatedFirstName,
    {
      timeout: 10000,
    },
  );
});

test("an edit form opened before the user verified a new email does not overwrite it", async ({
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
  await page.goto(`${gamma.url}/users`, { timeout: 30000 });
  await personWithText(page, "jhalpert").getByRole("link").first().click();
  await page.getByRole("button", { name: "Edit user" }).click();
  await page.getByLabel("Nick", { exact: true }).fill(uniqueCid("nick"));
  expect(
    await sql(
      env.postgres,
      "UPDATE g_user SET email='verified@example.org', version=coalesce(version, 0)+1 WHERE cid='jhalpert'",
    ),
  ).toBe("UPDATE 1");

  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("alert")).toContainText(
    "modified by someone else",
  );
  expect(
    await sql(env.postgres, "SELECT email FROM g_user WHERE cid='jhalpert'"),
  ).toBe("verified@example.org");

  await page.reload();
  await expect(page.getByLabel("Email", { exact: true })).toHaveValue(
    "verified@example.org",
  );
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("User updated")).toBeVisible();
});
