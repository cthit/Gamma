import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { sql } from "../../helpers/sql";
import {
  type GammaBootstrapApiKeyType,
  type GammaInstance,
} from "../../gamma-setup";

test("INFO keys can see only the configured group types of a person, on every endpoint that shows them", async ({
  request,
  gamma,
  env,
}) => {
  const key = getApiKeyCredentials(gamma, "INFO");
  const headers = { Authorization: makeAuthHeader(key) };
  const user = "bc605869-9a4d-46ec-8a29-d00819d4c195";
  const profile = async () => {
    const response = await request.get(
      `${gamma.url}/api/info/v1/users/${user}`,
      { headers },
    );
    expect(response.status()).toBe(200);
    return (await response.json()) as {
      user: { id: string };
      groups: { group: { superGroup: { type: string } } }[];
    };
  };
  const groupsThroughClientApi = async () => {
    const response = await request.get(
      `${gamma.url}/api/client/v1/groups/for/${user}`,
      { headers },
    );
    expect(response.status()).toBe(200);
    return (await response.json()) as { superGroup: { type: string } }[];
  };
  const empty = await profile();
  expect(empty.user.id).toBe(user);
  expect(empty.user).not.toHaveProperty("email");
  expect(empty.groups).toEqual([]);
  expect(await groupsThroughClientApi()).toEqual([]);
  await sql(
    env.postgres,
    `
    INSERT INTO g_api_key_to_super_group_type(settings_id,created_at,super_group_type_name)
    SELECT settings_id,now(),'board' FROM g_api_key_settings WHERE api_key_id='${key.id}'
  `,
  );
  expect((await profile()).groups.map((m) => m.group.superGroup.type)).toEqual([
    "board",
  ]);
  expect(
    (await groupsThroughClientApi()).map((g) => g.superGroup.type),
  ).toEqual(["board"]);
  const person = await request.get(`${gamma.url}/api/client/v1/users/${user}`, {
    headers,
  });
  expect(person.status()).toBe(200);
  expect(await person.json()).toMatchObject({ id: user, cid: "jhalpert" });
  expect(await person.json()).not.toHaveProperty("email");
});

test("a client key without an owning client is rejected before loading the catalog", async ({
  request,
  gamma,
  env,
}) => {
  const key = getApiKeyCredentials(gamma, "INFO");
  await sql(
    env.postgres,
    `UPDATE g_api_key SET key_type='CLIENT' WHERE api_key_id='${key.id}'`,
  );
  const response = await request.get(`${gamma.url}/api/client/v1/groups`, {
    headers: { Authorization: makeAuthHeader(key) },
  });
  expect(response.status()).toBe(401);
});

test("given api keys when calling routes outside their api scope then access is forbidden", async ({
  request,
  gamma,
}) => {
  const infoKeyAuthHeader = makeAuthHeader(getApiKeyCredentials(gamma, "INFO"));
  const accountScaffoldAuthHeader = makeAuthHeader(
    getApiKeyCredentials(gamma, "ACCOUNT_SCAFFOLD"),
  );

  const infoAgainstAccountScaffold = await request.get(
    `${gamma.url}/api/account-scaffold/v1/users`,
    {
      headers: {
        Accept: "application/json",
        Authorization: infoKeyAuthHeader,
      },
    },
  );

  expect(infoAgainstAccountScaffold.status()).toBe(403);
  expect(infoAgainstAccountScaffold.headers()["content-type"]).toContain(
    "application/json",
  );
  expect(await infoAgainstAccountScaffold.json()).toEqual({
    error: "Forbidden",
    message: "FORBIDDEN",
    status: 403,
  });

  const accountScaffoldAgainstClient = await request.get(
    `${gamma.url}/api/client/v1/groups`,
    {
      headers: {
        Accept: "application/json",
        Authorization: accountScaffoldAuthHeader,
      },
    },
  );

  expect(accountScaffoldAgainstClient.status()).toBe(403);
  expect(accountScaffoldAgainstClient.headers()["content-type"]).toContain(
    "application/json",
  );
  expect(await accountScaffoldAgainstClient.json()).toEqual({
    error: "Forbidden",
    message: "FORBIDDEN",
    status: 403,
  });
});

function getApiKeyCredentials(
  gamma: GammaInstance,
  type: GammaBootstrapApiKeyType,
): { id: string; token: string } {
  const credentials = gamma.apiKeys?.[type];
  if (!credentials) {
    throw new Error(`Bootstrap ${type} api key credentials were not captured`);
  }

  return credentials;
}

function makeAuthHeader(credentials: { id: string; token: string }): string {
  return `pre-shared ${credentials.id}:${credentials.token}`;
}
