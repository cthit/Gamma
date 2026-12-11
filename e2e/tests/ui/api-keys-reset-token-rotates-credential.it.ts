import {
  expect,
  testWithDefaultGamma as test,
} from "../../helpers/test-fixtures";
import {
  createApiKeyViaUi,
  readApiKeyCredentials,
} from "../../helpers/api-keys";
import { login } from "../../helpers/auth";
import { uniqueLabel } from "../../helpers/strings";
import { articleByHeading } from "../../helpers/a11y";

test("given an api key when resetting its token then old token is rejected and new token is accepted", async ({
  page,
  request,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  const prettyName = uniqueLabel("E2E Reset Key");
  const originalCredentials = await createApiKeyViaUi(page, gamma.url, {
    prettyName,
    svDescription: "E2E svensk beskrivning",
    enDescription: "E2E english description",
    keyType: "INFO",
  });

  const initialResponse = await request.get(`${gamma.url}/api/info/v1/blob`, {
    headers: {
      Authorization: `pre-shared ${originalCredentials.apiKeyId}:${originalCredentials.apiKeyToken}`,
    },
  });
  expect(initialResponse.ok()).toBe(true);

  page.once("dialog", async (dialog) => dialog.accept());
  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.request().method() === "POST" &&
        response
          .url()
          .endsWith("/rpc/gamma.web.v1.ApiKeysService/ResetApiKeyToken") &&
        response.status() >= 200 &&
        response.status() < 400,
    ),
    page.getByRole("button", { name: "Reset token" }).click(),
  ]);

  await expect(
    articleByHeading(page, "Credentials").getByRole("code").first(),
  ).not.toHaveText(originalCredentials.apiKeyToken);

  const resetCredentials = await readApiKeyCredentials(page);

  expect(resetCredentials.apiKeyToken).not.toEqual(
    originalCredentials.apiKeyToken,
  );

  const oldTokenResponse = await request.get(`${gamma.url}/api/info/v1/blob`, {
    headers: {
      Authorization: `pre-shared ${originalCredentials.apiKeyId}:${originalCredentials.apiKeyToken}`,
    },
  });
  expect(oldTokenResponse.status()).toBe(401);

  const newTokenResponse = await request.get(`${gamma.url}/api/info/v1/blob`, {
    headers: {
      Authorization: `pre-shared ${resetCredentials.apiKeyId}:${resetCredentials.apiKeyToken}`,
    },
  });
  expect(newTokenResponse.ok()).toBe(true);
});
