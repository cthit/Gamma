import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import { createUserClientViaUi } from "../../helpers/oauth";
import { uniqueLabel } from "../../helpers/strings";
import { articleByHeading, rowWithText } from "../../helpers/a11y";

const jhalpertUserId = "bc605869-9a4d-46ec-8a29-d00819d4c195";
// '#', '/' and '=' are valid in an email local part but must be
// percent-encoded in a mailto: href (RFC 6068), otherwise the
// recipient is cut short or misread.
const ownerEmail = "jhalpert#e2e/x=y@example.org";
const ownerMailto = "mailto:jhalpert%23e2e%2Fx%3Dy@example.org";

test("given a user-owned client when admin opens user clients page then the client is listed", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  const prettyName = uniqueLabel("E2E User Client");
  const { clientId, clientUid } = await createUserClientViaUi(
    page,
    gamma.url,
    prettyName,
  );
  expect(clientId).not.toBe("");

  await logout(page);

  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  await page.goto(`${gamma.url}/users/${jhalpertUserId}`, { timeout: 30000 });
  await page.getByRole("button", { name: "Edit user" }).click();
  await page.getByLabel("Email", { exact: true }).fill(ownerEmail);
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
  await expect(page.getByText("User updated")).toBeVisible({ timeout: 10000 });

  await page.goto(`${gamma.url}/user-clients`, { timeout: 30000 });

  const row = rowWithText(page, prettyName).first();
  await expect(row).toBeVisible({ timeout: 10000 });
  await expect(row.getByRole("link", { name: /Jim .*Halpert/ })).toBeVisible({
    timeout: 10000,
  });
  await expect(row.getByRole("code")).toHaveText(clientId);

  await row.getByRole("button", { name: "Show email" }).click();
  const rowEmailLink = row.getByRole("link", { name: ownerEmail });
  await expect(rowEmailLink).toBeVisible();
  await expect(rowEmailLink).toHaveAttribute("href", ownerMailto);

  await Promise.all([
    page.waitForURL(`**/clients/${clientUid}`, { timeout: 15000 }),
    row.getByRole("link", { name: prettyName, exact: true }).click(),
  ]);

  const clientDetails = articleByHeading(page, "Client details");
  await expect(
    clientDetails.getByRole("term").filter({ hasText: "Owned by" }),
  ).toBeVisible({ timeout: 10000 });
  const ownedBy = clientDetails
    .getByRole("definition")
    .filter({ has: page.getByRole("link", { name: "Big Tuna" }) });
  await expect(ownedBy).toBeVisible();
  await expect(ownedBy.getByRole("link", { name: "Big Tuna" })).toBeVisible();
  await ownedBy.getByRole("button", { name: "Show email" }).click();
  const ownerEmailLink = ownedBy.getByRole("link", { name: ownerEmail });
  await expect(ownerEmailLink).toBeVisible();
  await expect(ownerEmailLink).toHaveAttribute("href", ownerMailto);
});
