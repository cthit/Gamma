import { revealSecret } from "./private-fields";
import { expect, type Page } from "@playwright/test";
import { articleByHeading } from "./a11y";
import { defined } from "./defined";

export interface ClientApiCredentials {
  clientUid: string;
  clientId: string;
  clientSecret: string;
  redirectUri: string;
  apiKeyId: string;
  apiKeyToken: string;
}

export async function submitUserClientWithApiKey(
  page: Page,
  baseUrl: string,
  prettyName: string,
) {
  await page.goto(`${baseUrl}/my-clients/create`, { timeout: 30000 });
  await expect(page.getByText("Create new client")).toBeVisible({
    timeout: 10000,
  });

  const redirectUri = `${baseUrl}/oauth2/callback`;

  await page.getByLabel("Pretty name", { exact: true }).fill(prettyName);
  await page
    .getByLabel("Swedish description", { exact: true })
    .fill("API snapshot sv description");
  await page
    .getByLabel("English description", { exact: true })
    .fill("API snapshot en description");
  await page.getByLabel("Redirect url", { exact: true }).fill(redirectUri);
  await page.getByLabel("Generate api key", { exact: true }).check();
  await page.getByLabel("Include email scope", { exact: true }).check();

  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.request().method() === "POST" &&
        response
          .url()
          .endsWith("/rpc/gamma.web.v1.ClientsService/CreateMyClient") &&
        response.status() >= 200 &&
        response.status() < 400,
    ),
    page.getByRole("button", { name: "Create" }).click(),
  ]);

  await expect(page.getByText("Client details")).toBeVisible({
    timeout: 10000,
  });

  const clientId = (
    await articleByHeading(page, "Client details")
      .getByRole("code")
      .first()
      .innerText()
  ).trim();
  await page.waitForURL(/\/clients\/[0-9a-f-]+$/);
  const clientUid = defined(
    new URL(page.url()).pathname.split("/").at(-1),
    "the client's uid in the url",
  );
  return { clientId, clientUid, redirectUri };
}

export async function createUserClientWithApiKeyViaUi(
  page: Page,
  baseUrl: string,
  prettyName: string,
): Promise<ClientApiCredentials> {
  const { clientUid, clientId, redirectUri } = await submitUserClientWithApiKey(
    page,
    baseUrl,
    prettyName,
  );
  const clientSecret = await revealSecret(page, "client secret");
  const authorizationHeader = await revealSecret(page, "authorization header");

  const credentialsMatch = /pre-shared\s+([0-9a-fA-F-]+):(\S+)/.exec(
    authorizationHeader,
  );
  if (!credentialsMatch) {
    throw new Error("Could not parse client api key credentials from page");
  }

  const apiKeyId = credentialsMatch[1];
  const apiKeyToken = credentialsMatch[2];

  if (!apiKeyId || !apiKeyToken) {
    throw new Error("Parsed client api key credentials were empty");
  }

  return {
    clientUid,
    clientId,
    clientSecret,
    redirectUri,
    apiKeyId,
    apiKeyToken,
  };
}
