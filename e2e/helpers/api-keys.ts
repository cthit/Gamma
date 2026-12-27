import { revealSecret } from "./private-fields";
import { expect, type Page } from "@playwright/test";

export interface ApiKeyInput {
  prettyName: string;
  svDescription: string;
  enDescription: string;
  keyType: "INFO" | "ACCOUNT_SCAFFOLD" | "ALLOW_LIST";
}

export interface ApiKeyCredentials {
  apiKeyId: string;
  apiKeyToken: string;
}

const BUNDLE_LABELS: Record<ApiKeyInput["keyType"], string> = {
  INFO: "Directory info",
  ACCOUNT_SCAFFOLD: "Account provisioning",
  ALLOW_LIST: "Registration allowlist",
};

export async function createApiKeyViaUi(
  page: Page,
  baseUrl: string,
  input: ApiKeyInput,
): Promise<ApiKeyCredentials> {
  await page.goto(`${baseUrl}/api-keys/create`, { timeout: 30000 });
  await expect(
    page.getByRole("heading", { level: 2, name: "Create api key" }),
  ).toBeVisible({ timeout: 10000 });

  await page.getByLabel("Pretty name", { exact: true }).fill(input.prettyName);
  await page
    .getByLabel("Swedish description", { exact: true })
    .fill(input.svDescription);
  await page
    .getByLabel("English description", { exact: true })
    .fill(input.enDescription);
  await page
    .getByRole("radio", { name: BUNDLE_LABELS[input.keyType], exact: true })
    .check();

  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.request().method() === "POST" &&
        response
          .url()
          .endsWith("/rpc/gamma.web.v1.ApiKeysService/CreateApiKey") &&
        response.status() >= 200 &&
        response.status() < 400,
    ),
    page.getByRole("button", { name: "Create api key" }).click(),
  ]);

  await expect(page.getByText("Api key details")).toBeVisible({
    timeout: 10000,
  });

  return readApiKeyCredentials(page);
}

export async function readApiKeyCredentials(
  page: Page,
): Promise<ApiKeyCredentials> {
  const apiKeyToken = await revealSecret(page, "API key");
  const authorizationHeader = await revealSecret(page, "authorization header");

  const apiKeyIdMatch = /pre-shared\s+([0-9a-fA-F-]+):/.exec(
    authorizationHeader,
  );
  if (!apiKeyIdMatch) {
    throw new Error("Could not parse api key id from the authorization header");
  }
  const apiKeyId = apiKeyIdMatch[1];
  if (!apiKeyId) {
    throw new Error("Could not parse api key id from the authorization header");
  }

  return {
    apiKeyId,
    apiKeyToken,
  };
}
