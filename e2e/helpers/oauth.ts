import {
  createHash,
  randomBytes,
  createPublicKey,
  verify,
  type webcrypto,
} from "node:crypto";
import { expect, type Page, type APIRequestContext } from "@playwright/test";
import { articleByHeading } from "./a11y";
import { defined } from "./defined";

export interface CreatedUserClient {
  clientId: string;
  clientSecret: string;
  redirectUri: string;
  clientUid: string;
}

export async function createUserClientViaUi(
  page: Page,
  baseUrl: string,
  prettyName: string,
  options: {
    emailScope?: boolean;
    official?: boolean;
    superGroupId?: string;
  } = {},
): Promise<CreatedUserClient> {
  await page.goto(
    `${baseUrl}/${options.official ? "clients" : "my-clients"}/create`,
    { timeout: 30000 },
  );
  await expect(page.getByLabel("Pretty name", { exact: true })).toBeVisible();

  const redirectUri = `${baseUrl}/oauth2/callback`;

  await page.getByLabel("Pretty name", { exact: true }).fill(prettyName);
  await page
    .getByLabel("Swedish description", { exact: true })
    .fill("E2E svensk beskrivning");
  await page
    .getByLabel("English description", { exact: true })
    .fill("E2E english description");
  await page.getByLabel("Redirect url", { exact: true }).fill(redirectUri);
  await page
    .getByLabel("Include email scope", { exact: true })
    .setChecked(options.emailScope ?? true);

  if (options.superGroupId) {
    await page.getByRole("button", { name: "Add restriction" }).click();
    await page
      .getByRole("combobox", { name: "Super group restriction", exact: true })
      .selectOption(options.superGroupId);
  }

  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.request().method() === "POST" &&
        response
          .url()
          .endsWith(
            options.official
              ? "/rpc/gamma.web.v1.ClientsService/CreateOfficialClient"
              : "/rpc/gamma.web.v1.ClientsService/CreateMyClient",
          ) &&
        response.status() >= 200 &&
        response.status() < 400,
    ),
    page.getByRole("button", { name: "Create" }).click(),
  ]);

  await expect(page.getByText("Client details")).toBeVisible({
    timeout: 10000,
  });

  const clientSecret = (
    await articleByHeading(page, "Credentials")
      .getByRole("code")
      .first()
      .innerText()
  ).trim();
  const clientId = (
    await articleByHeading(page, "Client details")
      .getByRole("code")
      .first()
      .innerText()
  ).trim();

  await page.waitForURL(/\/clients\/[0-9a-f-]+$/);
  return {
    clientUid: defined(
      new URL(page.url()).pathname.split("/").at(-1),
      "the client's uid in the url",
    ),
    clientId,
    clientSecret,
    redirectUri,
  };
}

/**
 * Authorizes the client on the consent page, if Gamma asks for consent, and
 * waits for the client's callback.
 */
export async function authorizeIfAsked(page: Page): Promise<void> {
  const authorizeButton = page.getByRole("button", { name: "Authorize" });
  const atCallback = () =>
    new URL(page.url()).pathname.includes("/oauth2/callback");
  // Gamma goes straight to the callback when it needs no consent. Otherwise the consent page
  // shows the button once its data has loaded.
  await expect
    .poll(async () => atCallback() || (await authorizeButton.isVisible()), {
      timeout: 15000,
    })
    .toBe(true);
  if (!atCallback()) {
    await Promise.all([
      page.waitForURL("**/oauth2/callback**", { timeout: 15000 }),
      authorizeButton.click(),
    ]);
  }
}

export async function authorizeClientWithPkce(
  page: Page,
  baseUrl: string,
  clientId: string,
  redirectUri: string,
  options: {
    pkce?: boolean;
    scopes?: string;
    consent?: "required" | "none";
    beforeAuthorize?: (page: Page) => Promise<void>;
  } = {},
): Promise<{
  code: string;
  state: string;
  codeVerifier: string;
  nonce: string;
}> {
  const state = randomBytes(16).toString("hex");
  const nonce = randomBytes(16).toString("hex");
  const codeVerifier = randomBytes(32).toString("base64url");
  const codeChallenge = createHash("sha256")
    .update(codeVerifier)
    .digest("base64url");

  const authorizeUrl = new URL("/oauth2/authorize", baseUrl);
  authorizeUrl.search = new URLSearchParams({
    response_type: "code",
    client_id: clientId,
    redirect_uri: redirectUri,
    scope: options.scopes ?? "openid profile email",
    state,
    nonce,
    ...(options.pkce === false
      ? {}
      : { code_challenge: codeChallenge, code_challenge_method: "S256" }),
  }).toString();

  await page.goto(authorizeUrl.toString(), { timeout: 30000 });

  const authorizeButton = page.getByRole("button", { name: "Authorize" });
  if (options.consent === "required") {
    await expect(authorizeButton).toBeVisible();
  }
  if (options.beforeAuthorize) {
    await options.beforeAuthorize(page);
  }
  if (options.consent === "none") {
    await page.waitForURL("**/oauth2/callback**");
    await expect(authorizeButton).toHaveCount(0);
  } else {
    await authorizeIfAsked(page);
  }

  const callbackUrl = new URL(page.url());
  const code = callbackUrl.searchParams.get("code");
  const returnedState = callbackUrl.searchParams.get("state");

  expect(code).not.toBeNull();
  expect(returnedState).toBe(state);

  return {
    code: code ?? "",
    state,
    codeVerifier,
    nonce,
  };
}

export async function exchangeCode(
  request: APIRequestContext,
  baseUrl: string,
  client: Pick<CreatedUserClient, "clientId" | "clientSecret" | "redirectUri">,
  grant: { code: string; codeVerifier?: string },
  options: {
    method?: "basic" | "post";
    secret?: string;
    redirectUri?: string;
  } = {},
) {
  const secret = options.secret ?? client.clientSecret;
  return request.post(`${baseUrl}/oauth2/token`, {
    maxRedirects: 0,
    headers:
      options.method === "post"
        ? {}
        : {
            Authorization: `Basic ${Buffer.from(`${client.clientId}:${secret}`).toString("base64")}`,
          },
    form: {
      grant_type: "authorization_code",
      code: grant.code,
      redirect_uri: options.redirectUri ?? client.redirectUri,
      ...(grant.codeVerifier ? { code_verifier: grant.codeVerifier } : {}),
      ...(options.method === "post"
        ? { client_id: client.clientId, client_secret: secret }
        : {}),
    },
  });
}

export interface TokenResponse {
  access_token: string;
  id_token: string;
  token_type: string;
  scope: string;
}

export async function verifyTokenSignature(
  request: APIRequestContext,
  baseUrl: string,
  token: string,
): Promise<{ issuer: string; kid: string; claims: Record<string, unknown> }> {
  const discoveryResponse = await request.get(
    `${baseUrl}/.well-known/openid-configuration`,
  );
  expect(discoveryResponse.status()).toBe(200);
  const discovery = (await discoveryResponse.json()) as {
    issuer: string;
    jwks_uri: string;
  };
  const keysResponse = await request.get(discovery.jwks_uri);
  expect(keysResponse.status()).toBe(200);
  const { keys } = (await keysResponse.json()) as {
    keys: (webcrypto.JsonWebKey & { kid: string })[];
  };
  const [headerPart = "", payloadPart = "", signature = ""] = token.split(".");
  expect(headerPart && payloadPart && signature).toBeTruthy();
  const header = JSON.parse(
    Buffer.from(headerPart, "base64url").toString(),
  ) as { kid: string; alg: string };
  expect(header.alg).toBe("RS256");
  const jwk = keys.find((key) => key.kid === header.kid);
  expect(jwk).toBeDefined();
  expect(jwk).not.toHaveProperty("d");
  expect(
    verify(
      "RSA-SHA256",
      Buffer.from(`${headerPart}.${payloadPart}`),
      createPublicKey({
        key: defined(jwk, "the key the token names"),
        format: "jwk",
      }),
      Buffer.from(signature, "base64url"),
    ),
  ).toBe(true);
  const claims = JSON.parse(
    Buffer.from(payloadPart, "base64url").toString(),
  ) as Record<string, unknown>;
  return { issuer: discovery.issuer, kid: header.kid, claims };
}

export async function verifyIdentity(
  request: APIRequestContext,
  baseUrl: string,
  clientId: string,
  tokens: TokenResponse,
  nonce: string,
  email: string | null,
) {
  expect(tokens.token_type).toBe("Bearer");
  const { issuer, claims } = await verifyTokenSignature(
    request,
    baseUrl,
    tokens.id_token,
  );
  expect(claims["iss"]).toBe(issuer);
  expect(
    Array.isArray(claims["aud"]) ? claims["aud"] : [claims["aud"]],
  ).toContain(clientId);
  expect(claims["exp"]).toBeGreaterThan(Date.now() / 1000);
  expect(claims["nonce"]).toBe(nonce);
  expect(claims["sub"]).toBeTruthy();
  expect(claims["cid"]).toBe("mscott");
  expect(claims["nickname"]).toBe("Boss");
  const infoResponse = await request.get(`${baseUrl}/oauth2/userinfo`, {
    headers: { Authorization: `Bearer ${tokens.access_token}` },
    maxRedirects: 0,
  });
  expect(infoResponse.status()).toBe(200);
  const info = (await infoResponse.json()) as Record<string, unknown>;
  expect(info["sub"]).toBe(claims["sub"]);
  expect(info["given_name"]).toBe("Michael");
  expect(info["family_name"]).toBe("Scott");
  expect(info["cid"]).toBe("mscott");
  if (email) {
    expect(claims["email"]).toBe(email);
    expect(info["email"]).toBe(email);
  } else {
    expect(claims).not.toHaveProperty("email");
    expect(info).not.toHaveProperty("email");
  }
}
