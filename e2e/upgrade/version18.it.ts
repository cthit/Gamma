import { articleByHeading } from "../helpers/a11y";
import { adminCredentials } from "../helpers/gamma";
import { rpcJson } from "../helpers/rpc";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { toApiSnapshot } from "../helpers/api-snapshot";
import { login } from "../helpers/auth";
import { defined } from "../helpers/defined";
import {
  authorizeClientWithPkce,
  exchangeCode,
  type TokenResponse,
  verifyTokenSignature,
} from "../helpers/oauth";
import { sql } from "../helpers/sql";
import { createLegacyClient, expect, test } from "./fixture";

const owner = "88eec5c2-5ebb-4e13-9a76-fcc4dac9e74f";
const member = "bc605869-9a4d-46ec-8a29-d00819d4c195";

test("v18 clients, tokens, pending codes, profiles and sessions survive upgrade and restart", async ({
  page,
  request,
  env,
  upgrade,
}) => {
  const { original, restart } = upgrade;
  const { url } = original;
  const group = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
  const chairman = "7bb1db15-730d-4864-bfc3-99abe7c0ccf8";
  const deputy = "524db9a7-e8be-403e-a07c-a41803ea5ee7";
  const info = defined(original.apiKeys?.INFO, "INFO key");
  const scaffold = defined(original.apiKeys?.ACCOUNT_SCAFFOLD, "scaffold key");
  await sql(
    env.postgres,
    `INSERT INTO g_api_key_to_super_group_type(settings_id,created_at,super_group_type_name)
     SELECT settings_id,now(),super_group_type_name FROM g_api_key_settings CROSS JOIN g_super_group_type
     WHERE api_key_id IN ('${info.id}','${scaffold.id}') ON CONFLICT DO NOTHING;
     INSERT INTO g_api_key_account_scaffold_requires_managed(settings_id,created_at,super_group_type_name)
     SELECT settings_id,now(),super_group_type_name FROM g_api_key_settings JOIN g_api_key_to_super_group_type USING (settings_id)
     WHERE api_key_id='${scaffold.id}' AND lower(super_group_type_name)='board' ON CONFLICT DO NOTHING;
     INSERT INTO g_membership (created_at,user_id,group_id,post_id,unofficial_post_name)
     VALUES (now(),'${member}','${group}','${deputy}','Deputy boss');
     INSERT INTO g_gdpr_trained(user_id,created_at) VALUES ('${member}',now()) ON CONFLICT DO NOTHING`,
  );
  await login(page, url, "mscott", "password1337", "Boss");
  const picture = async () => {
    const response = await page.request.get(
      `${url}/images/user/avatar/${owner}`,
    );
    expect(response.status()).toBe(200);
    return (await response.body()).toString("base64");
  };
  const placeholder = await picture();
  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: Buffer.from(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9l8AAAAASUVORK5CYII=",
      "base64",
    ),
  });
  await page
    .getByRole("dialog", { name: "Your new avatar" })
    .getByRole("button", { name: "Upload avatar", exact: true })
    .click();
  await expect(
    page.getByText("You have uploaded a new avatar", { exact: true }),
  ).toBeVisible();
  const uploaded = await picture();
  expect(uploaded).not.toBe(placeholder);
  const stored = await sql(
    env.postgres,
    `SELECT avatar_uri FROM g_user_avatar_uri WHERE user_id='${owner}'`,
  );
  expect(stored).not.toBe("");
  const client = await createLegacyClient(page, url);
  const awaiting = await createLegacyClient(page, url, "Pending consent");
  const grant = await authorizeClientWithPkce(
    page,
    url,
    client.clientId,
    client.redirectUri,
    { consent: "required" },
  );
  const exchange = async (authorization: typeof grant) => {
    const response = await exchangeCode(request, url, client, authorization);
    expect(response.status()).toBe(200);
    return (await response.json()) as TokenResponse;
  };
  const tokens = await exchange(grant);
  const snapshot = async (path: string, authorization: string) => {
    const response = await request.get(url + path, {
      headers: { Authorization: authorization, Accept: "application/json" },
      maxRedirects: 0,
    });
    expect(response.status(), path).toBe(200);
    return await toApiSnapshot(response);
  };
  const userInfo = (token: string) =>
    snapshot("/oauth2/userinfo", "Bearer " + token);
  const infoKey = `pre-shared ${info.id}:${info.token}`;
  const scaffoldKey = `pre-shared ${scaffold.id}:${scaffold.token}`;
  const api = async () => ({
    claims: await userInfo(tokens.access_token),
    profile: await snapshot("/api/info/v1/users/" + member, infoKey),
    groups: await snapshot("/api/info/v1/blob", infoKey),
    scaffoldGroups: await snapshot(
      "/api/account-scaffold/v1/supergroups",
      scaffoldKey,
    ),
    scaffoldUsers: await snapshot(
      "/api/account-scaffold/v1/users",
      scaffoldKey,
    ),
    catalog: await snapshot("/api/client/v1/groups", client.header),
    parents: await snapshot("/api/client/v1/superGroups", client.header),
    users: await snapshot("/api/client/v1/users", client.header),
    owner: await snapshot("/api/client/v1/users/" + owner, client.header),
    memberships: await snapshot(
      "/api/client/v1/groups/for/" + owner,
      client.header,
    ),
    authorities: await snapshot("/api/client/v1/authorities", client.header),
  });
  const before = await api();
  expect(before.claims.body).toMatchObject({
    cid: "mscott",
    email: "mscott@example.org",
  });
  expect(before.groups.body).not.toEqual([]);
  const { groups } = before.profile.body as {
    groups: { group: { id: string }; post: { id: string } }[];
  };
  expect(
    groups
      .filter((entry) => entry.group.id === group)
      .map((entry) => entry.post.id)
      .sort(),
  ).toEqual([chairman, deputy].sort());
  expect(before.scaffoldUsers.body).not.toEqual([]);
  const pending = await authorizeClientWithPkce(
    page,
    url,
    client.clientId,
    client.redirectUri,
    { consent: "none" },
  );
  const approved = await authorizeClientWithPkce(
    page,
    url,
    awaiting.clientId,
    awaiting.redirectUri,
    {
      consent: "required",
      beforeAuthorize: async () => {
        await restart();
      },
    },
  );
  const result = await exchangeCode(request, url, awaiting, approved);
  expect(result.status()).toBe(200);
  const afterConsent = (await result.json()) as TokenResponse;
  expect(await userInfo(afterConsent.access_token)).toEqual(before.claims);
  const issued = await exchange(pending);
  await verifyTokenSignature(request, url, tokens.id_token);
  await verifyTokenSignature(request, url, issued.id_token);
  const verify = async () => {
    await page.goto(url);
    await expect(page.getByText("Hey, Boss!")).toBeVisible();
    expect(await picture()).toBe(uploaded);
    expect(
      await sql(
        env.postgres,
        `SELECT avatar_uri FROM g_user_avatar_uri WHERE user_id='${owner}'`,
      ),
    ).toBe(stored);
    expect(
      await sql(env.postgres, "SELECT count(*) FROM g_image_removal"),
    ).toBe("0");
    expect(await api()).toEqual(before);
    expect(await userInfo(issued.access_token)).toEqual(before.claims);
    await page.goto(url + "/groups/" + group);
    const roster = page.getByRole("region", { name: "Members", exact: true });
    const person = roster
      .getByRole("listitem")
      .filter({ hasText: "Jim Halpert" });
    await expect(person).toHaveCount(1);
    await expect(person).toContainText("root");
    await expect(person).toContainText("Deputy boss");
  };
  await verify();
  await restart();
  await verify();
  expect((await exchangeCode(request, url, client, pending)).status()).toBe(
    400,
  );
});

test("a CLIENT key whose client is gone is reported before the upgrade and deleted by it", async ({
  request,
  upgrade,
  env,
}) => {
  const { original, restart } = upgrade;
  const key = defined(original.apiKeys?.INFO, "INFO key");
  const report = await readFile(
    path.resolve(__dirname, "../../operations/check-client-keys.sql"),
    "utf8",
  );
  const superGroups = () =>
    request.get(original.url + "/api/client/v1/superGroups", {
      headers: { Authorization: `pre-shared ${key.id}:${key.token}` },
    });
  expect(await sql(env.postgres, report)).toBe("");
  await sql(
    env.postgres,
    `UPDATE g_api_key SET key_type='CLIENT' WHERE api_key_id='${key.id}'`,
  );
  expect((await superGroups()).status()).toBe(200);
  expect(await sql(env.postgres, report)).toContain(key.id);
  await restart();
  expect((await superGroups()).status()).toBe(401);
  expect(
    await sql(
      env.postgres,
      `SELECT k.api_key_id FROM g_api_key k
       JOIN g_api_key_scope s ON s.api_key_id = k.api_key_id AND s.scope = 'clients:self'
       WHERE NOT EXISTS (SELECT 1 FROM g_client_api_key c WHERE c.api_key_id = k.api_key_id)`,
    ),
  ).toBe("");
});

test("an INFO key keeps every endpoint it could read, and a person's groups respect the same configured types as the bulk API after upgrade", async ({
  page,
  request,
  upgrade,
  env,
}) => {
  const { original, restart } = upgrade;
  const info = defined(original.apiKeys?.INFO, "INFO key");
  const report = await readFile(
    path.resolve(__dirname, "../../operations/check-info-key-scopes.sql"),
    "utf8",
  );
  const { cid, password } = adminCredentials(original);
  await login(page, original.url, cid, password, "admin");
  const { superGroupTypes } = await rpcJson<{ superGroupTypes: string[] }>(
    page,
    original.url,
    "ApiKeysService/GetApiKey",
    { id: info.id },
  );
  const grant = async (
    types: string[],
    ui: { heading: string; toast: string },
  ) => {
    await page.goto(original.url + "/api-keys/" + info.id);
    const card = articleByHeading(page, ui.heading);
    for (const type of types) {
      await card.getByRole("button", { name: "Add type", exact: true }).click();
      await card
        .getByRole("combobox", { name: "Super group type", exact: true })
        .last()
        .selectOption(type);
    }
    await card.getByRole("button", { name: "Save", exact: true }).click();
    await expect(page.getByText(ui.toast)).toBeVisible();
  };
  const read = async (path: string) => {
    const response = await request.get(original.url + "/api/" + path, {
      headers: { Authorization: `pre-shared ${info.id}:${info.token}` },
    });
    expect(response.status()).toBe(200);
    return response.json() as Promise<unknown>;
  };
  const get = (path: string) => read("info/v1/" + path);
  const person = () => read("client/v1/users/" + member);
  const groups = async () =>
    (await read("client/v1/groups/for/" + member)) as {
      superGroup: { type: string };
    }[];
  const profile = async () =>
    (await get("users/" + member)) as {
      user: { id: string };
      groups: { group: { superGroup: { type: string } } }[];
    };
  const bulkTypes = async () =>
    ((await get("blob")) as { type: string }[]).map((item) => item.type).sort();
  await grant(["board"], {
    heading: "Info settings",
    toast: "Info settings saved",
  });
  expect(await bulkTypes()).toEqual(["board"]);
  const before = await profile();
  expect(before.groups.map((m) => m.group.superGroup.type).sort()).toEqual([
    "alumni",
    "alumni",
    "board",
    "committee",
  ]);
  const personBefore = await person();
  const groupsBefore = await groups();
  expect(groupsBefore).toHaveLength(before.groups.length);
  const affected = await sql(env.postgres, report);
  expect(affected).toContain(info.id);
  expect(affected).toContain("alumni");
  expect(affected).toContain("committee");
  expect(affected).not.toContain("board");
  await restart();
  expect(await bulkTypes()).toEqual(["board"]);
  const after = await profile();
  expect(after.user).toEqual(before.user);
  expect(after.groups).toEqual(
    before.groups.filter((m) => m.group.superGroup.type === "board"),
  );
  expect(await person()).toEqual(personBefore);
  expect(await groups()).toEqual(
    groupsBefore.filter((group) => group.superGroup.type === "board"),
  );
  await grant(
    superGroupTypes.filter((type) => type !== "board"),
    {
      heading: "Directory super-group types",
      toast: "Directory settings saved",
    },
  );
  expect(await bulkTypes()).toEqual([...superGroupTypes].sort());
  expect(
    await sql(
      env.postgres,
      `SELECT DISTINCT s.super_group_type_name
       FROM g_super_group s
       JOIN g_group g USING (super_group_id)
       JOIN g_membership m USING (group_id)
       JOIN g_user u USING (user_id)
       WHERE u.locked IS NOT TRUE
         AND NOT EXISTS (
           SELECT 1 FROM g_key_directory_super_group_type t
           WHERE t.api_key_id = '${info.id}' AND t.super_group_type_name = s.super_group_type_name
         )`,
    ),
  ).toBe("");
  expect((await profile()).groups).toEqual(
    expect.arrayContaining(before.groups),
  );
  expect(await groups()).toEqual(expect.arrayContaining(groupsBefore));
});
