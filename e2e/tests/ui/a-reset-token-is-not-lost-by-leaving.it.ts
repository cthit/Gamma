import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { holdCalls } from "../../helpers/hold-calls";
import { rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

// Resetting a token revokes the old one as the call is made, and the new one is shown once, on
// the page that reset it. A user who left that page before the answer came would leave the new
// token with a page that is gone, and nobody would have either. So the page can't be left while
// the reset is under way: its links do nothing, and closing or reloading it asks first.

test("an api key's page can't be left while its token is reset", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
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
  const path = `/api-keys/${credentials.apiKeyId}`;
  await page.goto(`${gamma.url}${path}`);
  await expect(articleByHeading(page, "Credentials")).toHaveCount(0);

  const release = await holdCalls(page, "ApiKeysService/ResetApiKeyToken");
  page.once("dialog", async (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Reset token", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "Reset token", exact: true }),
  ).toBeDisabled();

  // A link does nothing meanwhile.
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  expect(new URL(page.url()).pathname).toBe(path);
  // And closing the page asks first.
  const asked = page.waitForEvent("dialog");
  await page.close({ runBeforeUnload: true });
  const leave = await asked;
  expect(leave.type()).toBe("beforeunload");
  await leave.dismiss();

  release();
  // The new token is shown, once, on the page.
  await expect(
    articleByHeading(page, "Credentials").getByRole("code").first(),
  ).toBeVisible();
  // And the page can be left again.
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.waitForURL((url) => url.pathname === "/");
});
