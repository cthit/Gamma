import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import {
  authorizeClientWithPkce,
  createUserClientViaUi,
  exchangeCode,
} from "../../helpers/oauth";
import { uniqueLabel } from "../../helpers/strings";
import { rowWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { sql } from "../../helpers/sql";

test("a restricted client admits a member of its super group and refuses a nonmember", async ({
  page,
  request,
  gamma,
  env,
}) => {
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
  );
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    uniqueLabel("Restricted client"),
    {
      official: true,
      superGroupId: "364a359a-f9eb-4d81-bb99-25cc5adf176d",
    },
  );
  await logout(page);
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const grant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
    { consent: "required" },
  );
  const accepted = await exchangeCode(request, gamma.url, client, grant);
  expect(accepted.status()).toBe(200);
  expect(
    ((await accepted.json()) as { access_token: string }).access_token,
  ).toBeTruthy();

  await page.goto(gamma.url);
  await logout(page);
  expect(
    await sql(
      env.postgres,
      `UPDATE g_client_restriction SET restriction_id=NULL WHERE client_uid='${client.clientUid}'`,
    ),
  ).toBe("UPDATE 1");
  await login(page, gamma.url, "amartin", "password1337", "Pumpkin");
  const url = new URL("/oauth2/authorize", gamma.url);
  url.search = new URLSearchParams({
    response_type: "code",
    client_id: client.clientId,
    redirect_uri: client.redirectUri,
    scope: "openid profile email",
    state: "restricted-nonmember",
  }).toString();
  const denied = await page.goto(url.toString());
  expect(denied?.status()).toBe(403);
  await expect(
    page.getByRole("heading", { name: "Missing access to client" }),
  ).toBeVisible();
  expect(new URL(page.url()).searchParams.has("code")).toBe(false);
  await expect(
    page.getByRole("button", { name: "Authorize", exact: true }),
  ).toHaveCount(0);
  await page.goto(`${gamma.url}/me/accepted-clients`);
  await expect(rowWithText(page, "Restricted client")).toHaveCount(0);
});

test("a restricted client can revoke a token after its user left the required group", async ({
  page,
  request,
  gamma,
  env,
}) => {
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
  );
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    uniqueLabel("Restricted client"),
    {
      official: true,
      superGroupId: "364a359a-f9eb-4d81-bb99-25cc5adf176d",
    },
  );
  await logout(page);
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const grant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
    { consent: "required" },
  );
  const issued = await exchangeCode(request, gamma.url, client, grant);
  expect(issued.status()).toBe(200);
  const { access_token: token } = (await issued.json()) as {
    access_token: string;
  };
  const userInfo = () =>
    request.get(`${gamma.url}/oauth2/userinfo`, {
      headers: { Authorization: `Bearer ${token}` },
    });
  expect((await userInfo()).status()).toBe(200);

  expect(
    await sql(
      env.postgres,
      "DELETE FROM g_membership m USING g_user u WHERE u.user_id=m.user_id AND u.cid='jhalpert'",
    ),
  ).toMatch(/^DELETE [1-9]/);
  const url = new URL("/oauth2/authorize", gamma.url);
  url.search = new URLSearchParams({
    response_type: "code",
    client_id: client.clientId,
    redirect_uri: client.redirectUri,
    scope: "openid profile email",
    state: "left-the-group",
  }).toString();
  const denied = await page.goto(url.toString());
  expect(denied?.status()).toBe(403);
  await expect(
    page.getByRole("heading", { name: "Missing access to client" }),
  ).toBeVisible();
  expect(new URL(page.url()).searchParams.has("code")).toBe(false);

  const revoked = await request.post(`${gamma.url}/oauth2/revoke`, {
    headers: {
      Authorization: `Basic ${Buffer.from(`${client.clientId}:${client.clientSecret}`).toString("base64")}`,
    },
    form: { token },
  });
  expect(revoked.status()).toBe(200);
  expect((await userInfo()).status()).toBe(401);
});

test("a code issued before its user left the required group is refused as an invalid grant and can still be revoked", async ({
  page,
  request,
  gamma,
  env,
}) => {
  await login(
    page,
    gamma.url,
    adminCredentials(gamma).cid,
    adminCredentials(gamma).password,
  );
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    uniqueLabel("Restricted client"),
    {
      official: true,
      superGroupId: "364a359a-f9eb-4d81-bb99-25cc5adf176d",
    },
  );
  await logout(page);
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const grant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
    { consent: "required" },
  );
  expect(
    await sql(
      env.postgres,
      "DELETE FROM g_membership m USING g_user u WHERE u.user_id=m.user_id AND u.cid='jhalpert'",
    ),
  ).toMatch(/^DELETE [1-9]/);

  const refused = await exchangeCode(request, gamma.url, client, grant);
  expect(refused.status()).toBe(400);
  expect(await refused.json()).toMatchObject({ error: "invalid_grant" });

  const revoke = () =>
    request.post(`${gamma.url}/oauth2/revoke`, {
      headers: {
        Authorization: `Basic ${Buffer.from(`${client.clientId}:${client.clientSecret}`).toString("base64")}`,
      },
      form: { token: grant.code },
    });
  expect((await revoke()).status()).toBe(200);
  expect((await revoke()).status()).toBe(200);
  expect(
    await sql(
      env.postgres,
      "INSERT INTO g_membership(created_at,user_id,group_id,post_id) SELECT now(),u.user_id,g.group_id,p.post_id FROM g_user u, (SELECT group_id FROM g_group WHERE super_group_id='364a359a-f9eb-4d81-bb99-25cc5adf176d' LIMIT 1) g, (SELECT post_id FROM g_post LIMIT 1) p WHERE u.cid='jhalpert'",
    ),
  ).toMatch(/^INSERT 0 1/);
  const afterRevocation = await exchangeCode(request, gamma.url, client, grant);
  expect(afterRevocation.status()).toBe(400);
  expect(await afterRevocation.json()).toMatchObject({
    error: "invalid_grant",
  });
});
