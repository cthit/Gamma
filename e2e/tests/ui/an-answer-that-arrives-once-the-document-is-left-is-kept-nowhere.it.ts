import { signal } from "../../helpers/hold-calls";
import { confirmReset } from "../../helpers/credentials-dialog";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { leaveDocument } from "../../helpers/document-left";
import { adminCredentials } from "../../helpers/gamma";
import { heapHolds, protobufField } from "../../helpers/heap";
import { heldQueryClient, holdQueryClient } from "../../helpers/query-cache";
import { callHeaders, rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

test("a reset token whose answer arrives once the document is left is nowhere in the page's memory", async ({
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
  await page.goto(`${gamma.url}/api-keys/${credentials.apiKeyId}`);
  await expect(
    articleByHeading(page, "Directory super-group types"),
  ).toBeVisible();

  const { promise: released, resolve: release } = signal();
  let token: string | undefined;
  const { promise: answer, resolve: answered } = signal();
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/ResetApiKeyToken",
    async (route) => {
      await released;
      const response = await route.fetch({
        headers: {
          ...route.request().headers(),
          ...callHeaders(gamma.url),
          "Content-Type": "application/proto",
        },
      });
      const newCredentials = protobufField(await response.body(), 1);
      token =
        newCredentials === undefined
          ? undefined
          : protobufField(newCredentials, 2)?.toString("utf8");
      await route.fulfill({ response }).catch(() => undefined);
      answered();
    },
  );
  await confirmReset(page, "Reset token");
  await expect(
    page.getByRole("button", { name: "Reset token", exact: true }),
  ).toBeDisabled();

  await holdQueryClient(page);
  await leaveDocument(page);
  release();
  await answer;
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );

  expect(token).toMatch(/.{16,}/);
  const newToken = token ?? "";
  expect(await heapHolds(page, newToken)).toBe(false);
  expect(
    (await heldQueryClient(page)).strings.filter((string) =>
      string.includes(newToken),
    ),
  ).toEqual([]);
});
