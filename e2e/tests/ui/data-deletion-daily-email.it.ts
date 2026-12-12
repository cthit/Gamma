import { expect, testWithMockGammaEnv } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import {
  authorizeClientWithPkce,
  createUserClientViaUi,
} from "../../helpers/oauth";
import { uniqueLabel } from "../../helpers/strings";
import { waitForMail } from "../../helpers/mail";
import { adminCredentials } from "../../helpers/gamma";

const test = testWithMockGammaEnv({
  DATA_DELETION_DIGEST_CRON: "*/5 * * * * *",
});

test("given an open data deletion request when the daily email is sent then the recipients get the deadline and a link, but no personal data", async ({
  page,
  gamma,
  env,
}) => {
  const officialName = uniqueLabel("Official");
  const recipient = "dpo@example.org";

  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
  );
  const official = await createUserClientViaUi(page, gamma.url, officialName, {
    official: true,
  });
  await page.goto(`${gamma.url}/data-deletion`, { timeout: 30000 });
  await page.getByLabel("Email", { exact: true }).fill(recipient);
  await page.getByRole("button", { name: "Add" }).click();
  const recipients = page.getByRole("table", { name: "Daily email" });
  const remove = recipients.getByRole("button", {
    name: "Remove recipient 1",
    exact: true,
  });
  await expect(remove).toBeVisible({ timeout: 10000 });
  expect(await recipients.ariaSnapshot()).not.toContain(recipient);
  await remove.click();
  const confirm = page.getByRole("alertdialog", {
    name: "Remove this recipient?",
  });
  await expect(confirm.getByRole("button", { name: "Cancel" })).toBeFocused();
  expect(await confirm.ariaSnapshot()).not.toContain(recipient);
  const show = confirm.getByRole("button", { name: "Show email", exact: true });
  await show.click();
  expect(await confirm.ariaSnapshot()).toContain(recipient);
  await page.keyboard.press("Escape");
  await expect(show).toBeFocused();
  expect(await confirm.ariaSnapshot()).not.toContain(recipient);
  await page.keyboard.press("Escape");
  await expect(remove).toBeFocused();
  await logout(page);

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await authorizeClientWithPkce(
    page,
    gamma.url,
    official.clientId,
    official.redirectUri,
    { consent: "required" },
  );
  await page.goto(`${gamma.url}/delete-your-account`, { timeout: 30000 });
  await page
    .getByLabel("Confirm password", { exact: true })
    .fill("password1337");
  await Promise.all([
    page.waitForURL("**/login?deleted", { timeout: 15000 }),
    page.getByRole("button", { name: "Delete the account" }).click(),
  ]);

  const body = await waitForMail(
    env.gotify,
    recipient,
    /Action required: 1 data deletion request/,
    30000,
  );
  expect(body).toContain("within one month");
  expect(body).toMatch(/- \d{4}-\d{2}-\d{2}: 1 request, \d+ days? left/);
  expect(body).toMatch(/https?:\/\/\S+\/data-deletion/);
  expect(body).not.toContain("jhalpert");
  expect(body).not.toContain("bc605869-9a4d-46ec-8a29-d00819d4c195");
  expect(body).not.toContain(officialName);
});
