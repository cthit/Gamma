import { queryCounts, resetQueryCounts } from "../../helpers/sql";
import { createHash, randomBytes } from "node:crypto";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { articleByHeading } from "../../helpers/a11y";
import { signInWithPassword } from "../../helpers/auth";
import { authorizeIfAsked, createUserClientViaUi } from "../../helpers/oauth";

test("oauth2 userinfo returns expected claims for mscott", async ({
  page,
  request,
  gamma,
  env,
}) => {
  await page.goto(gamma.url, { timeout: 60000 });
  await expect(page.getByRole("heading", { name: "Gamma" })).toBeVisible({
    timeout: 60000,
  });

  await signInWithPassword(page, gamma.url, "mscott", "password1337");

  await expect(page.getByText("Hey, Boss!")).toBeVisible({ timeout: 10000 });

  const { clientId, clientSecret, redirectUri } = await createUserClientViaUi(
    page,
    gamma.url,
    "E2E OIDC Client",
    { emailScope: true },
  );
  await expect(articleByHeading(page, "Credentials")).toBeVisible();

  expect(clientSecret).not.toEqual("");
  expect(clientId).not.toEqual("");

  const state = "e2e-state";
  const codeVerifier = randomBytes(32).toString("base64url");
  const codeChallenge = createHash("sha256")
    .update(codeVerifier)
    .digest("base64url");

  const authorizeUrl = new URL("/oauth2/authorize", gamma.url);
  authorizeUrl.search = new URLSearchParams({
    response_type: "code",
    client_id: clientId,
    redirect_uri: redirectUri,
    scope: "openid profile email",
    state,
    code_challenge: codeChallenge,
    code_challenge_method: "S256",
  }).toString();

  await page.goto(authorizeUrl.toString(), { timeout: 30000 });
  await authorizeIfAsked(page);

  const callbackUrl = new URL(page.url());
  const authorizationCode = callbackUrl.searchParams.get("code");
  const returnedState = callbackUrl.searchParams.get("state");

  expect(authorizationCode).not.toBeNull();
  expect(returnedState).toBe(state);

  const basicAuth = Buffer.from(`${clientId}:${clientSecret}`).toString(
    "base64",
  );
  await resetQueryCounts(env.postgres);
  const tokenResponse = await request.post(`${gamma.url}/oauth2/token`, {
    headers: {
      Authorization: `Basic ${basicAuth}`,
    },
    form: {
      grant_type: "authorization_code",
      code: authorizationCode ?? "",
      redirect_uri: redirectUri,
      code_verifier: codeVerifier,
    },
  });

  expect(tokenResponse.ok()).toBe(true);
  const exchange = await queryCounts(env.postgres);
  expect(exchange.tokenLookups, "PKCE verification and code exchange").toBe(2);
  expect(exchange.total).toBeLessThanOrEqual(15);

  const tokenJson = (await tokenResponse.json()) as {
    access_token: string;
    token_type: string;
    scope: string;
  };

  expect(tokenJson.access_token).toBeTruthy();
  expect(tokenJson.token_type).toEqual("Bearer");
  expect(tokenJson.scope).toContain("openid");
  expect(tokenJson.scope).toContain("profile");
  expect(tokenJson.scope).toContain("email");

  await resetQueryCounts(env.postgres);
  const userInfoResponse = await request.get(`${gamma.url}/oauth2/userinfo`, {
    headers: {
      Authorization: `Bearer ${tokenJson.access_token}`,
    },
  });

  expect(userInfoResponse.ok()).toBe(true);
  const userInfoQueries = await queryCounts(env.postgres);
  expect(userInfoQueries.tokenLookups).toBe(1);
  expect(userInfoQueries.total).toBeLessThanOrEqual(6);

  const userInfo = (await userInfoResponse.json()) as Record<string, unknown>;
  expect(userInfo["cid"]).toEqual("mscott");
  expect(userInfo["given_name"]).toEqual("Michael");
  expect(userInfo["family_name"]).toEqual("Scott");
  expect(userInfo["nickname"]).toEqual("Boss");
  expect(userInfo["name"]).toEqual("Michael 'Boss' Scott");
  expect(userInfo["email"]).toEqual("mscott@example.org");
  expect(userInfo["locale"]).toEqual("en");
  expect(String(userInfo["picture"])).toMatch(
    /\/images\/user\/avatar\/[0-9a-f-]{36}\?v=[0-9a-f]{16}$/,
  );
  expect(userInfo["sub"]).toBeTruthy();
});
