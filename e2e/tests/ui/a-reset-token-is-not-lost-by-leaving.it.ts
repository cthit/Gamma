import { confirmReset } from "../../helpers/credentials-dialog";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { holdCalls } from "../../helpers/hold-calls";
import { rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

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
  await confirmReset(page, "Reset token");
  await expect(
    page.getByRole("button", { name: "Reset token", exact: true }),
  ).toBeDisabled();

  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  expect(new URL(page.url()).pathname).toBe(path);
  const asked = page.waitForEvent("dialog");
  await page.close({ runBeforeUnload: true });
  const leave = await asked;
  expect(leave.type()).toBe("beforeunload");
  await leave.dismiss();

  release();
  await expect(
    articleByHeading(page, "Credentials").getByRole("button", {
      name: "Show API key",
      exact: true,
    }),
  ).toBeVisible();
  await page.getByRole("link", { name: "Home", exact: true }).click();
  await page.waitForURL((url) => url.pathname === "/");
});
