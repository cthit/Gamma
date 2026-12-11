import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading } from "../../helpers/a11y";
import { leaveDocument } from "../../helpers/document-left";
import { adminCredentials } from "../../helpers/gamma";
import { heapHolds, protobufField } from "../../helpers/heap";
import { heldQueryClient, holdQueryClient } from "../../helpers/query-cache";
import { callHeaders, rpcJson } from "../../helpers/rpc";
import { uniqueLabel } from "../../helpers/strings";

// Leaving the document is final: the browser may keep it in its back-forward cache, with whatever
// its memory holds. So as it is left, every call under way is aborted, and whatever still runs
// keeps nothing: an answer that holds a secret, such as the new token of an api key, is neither
// handed over for later, nor kept by a message that offers to show it, nor by any cache.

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
  await expect(articleByHeading(page, "Info settings")).toBeVisible();

  // Gamma resets the token, and its answer is held until the document is left.
  let release = () => {
    // Replaced below.
  };
  const released = new Promise<void>((resolve) => {
    release = resolve;
  });
  let token: string | undefined;
  let answered = () => {
    // Replaced below.
  };
  const answer = new Promise<void>((resolve) => {
    answered = resolve;
  });
  await page.route(
    "**/rpc/gamma.web.v1.ApiKeysService/ResetApiKeyToken",
    async (route) => {
      await released;
      // Made as the browser made it: from Gamma's page.
      const response = await route.fetch({
        headers: {
          ...route.request().headers(),
          ...callHeaders(gamma.url),
          "Content-Type": "application/proto",
        },
      });
      // ResetApiKeyTokenResponse { credentials = 1 { token = 2 } }
      const newCredentials = protobufField(await response.body(), 1);
      token =
        newCredentials === undefined
          ? undefined
          : protobufField(newCredentials, 2)?.toString("utf8");
      // The page gets it, unless it no longer waits for it.
      await route.fulfill({ response }).catch(() => undefined);
      answered();
    },
  );
  page.once("dialog", (dialog) => {
    void dialog.accept();
  });
  await page.getByRole("button", { name: "Reset token", exact: true }).click();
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
  // Nothing of the page's memory holds it: no handover, no message, no cache.
  expect(await heapHolds(page, newToken)).toBe(false);
  expect(
    (await heldQueryClient(page)).strings.filter((string) =>
      string.includes(newToken),
    ),
  ).toEqual([]);
});
