import type { APIResponse, Page } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { rpc, rpcErrorCode, rpcJson, rpcWith } from "../../helpers/rpc";
import { uniqueCid, uniqueLabel } from "../../helpers/strings";

const DIGIT = "aed27030-ad90-4526-855c-1e909b1dcecb";

async function failure(
  response: APIResponse,
): Promise<{ code?: string; message?: string }> {
  expect(response.ok()).toBe(false);
  return (await response.json()) as { code?: string; message?: string };
}

async function createSuperGroup(
  page: Page,
  url: string,
  type = "committee",
): Promise<string> {
  const { id } = await rpcJson<{ id: string }>(
    page,
    url,
    "SuperGroupsService/CreateSuperGroup",
    {
      superGroup: {
        name: uniqueCid("sg"),
        prettyName: uniqueLabel("E2E SG").slice(0, 30),
        type,
        svDescription: "E2E",
        enDescription: "E2E",
      },
    },
  );
  return id;
}

async function createOfficialClient(
  page: Page,
  url: string,
  restrictions: string[] = [],
): Promise<string> {
  const { id } = await rpcJson<{ id: string }>(
    page,
    url,
    "ClientsService/CreateOfficialClient",
    {
      prettyName: uniqueLabel("E2E client").slice(0, 25),
      svDescription: "E2E",
      enDescription: "E2E",
      redirectUrl: "https://example.org/callback",
      restrictions,
    },
  );
  return id;
}

async function createSuperGroupType(page: Page, url: string): Promise<string> {
  const type = uniqueCid("type");
  await rpcJson(page, url, "SuperGroupTypesService/CreateSuperGroupType", {
    type,
  });
  return type;
}

async function createApiKey(
  page: Page,
  url: string,
  keyType: string,
): Promise<string> {
  const { credentials } = await rpcJson<{ credentials: { apiKeyId: string } }>(
    page,
    url,
    "ApiKeysService/CreateApiKey",
    {
      prettyName: uniqueLabel("E2E key").slice(0, 25),
      svDescription: "E2E",
      enDescription: "E2E",
      keyType,
    },
  );
  return credentials.apiKeyId;
}

async function restrictionsOf(
  page: Page,
  url: string,
  client: string,
): Promise<string[]> {
  const response = await rpcJson<{
    client?: { restrictions?: { id: string }[] };
  }>(page, url, "ClientsService/GetClient", { id: client });
  return (response.client?.restrictions ?? []).map(
    (superGroup) => superGroup.id,
  );
}

test("saving a deleted group or super group tells the editor that the changes were not saved", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );
  const superGroupId = await createSuperGroup(page, gamma.url);
  const { id } = await rpcJson<{ id: string }>(
    page,
    gamma.url,
    "GroupsService/CreateGroup",
    {
      group: {
        name: uniqueCid("group"),
        prettyName: "Original",
        yearKind: "YEAR_KIND_NONE",
        superGroupId,
      },
    },
  );

  await page.goto(`${gamma.url}/groups/${id}`);
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await page.getByLabel("Pretty name", { exact: true }).fill("Changed");
  await rpcJson(page, gamma.url, "GroupsService/DeleteGroup", { id });
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByRole("alert")).toContainText(
    "This group no longer exists. Your changes were not saved.",
  );

  await page.goto(`${gamma.url}/super-groups/${superGroupId}`);
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  await page.getByLabel("Pretty name", { exact: true }).fill("Changed");
  await rpcJson(page, gamma.url, "SuperGroupsService/DeleteSuperGroup", {
    id: superGroupId,
  });
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByRole("alert")).toContainText(
    "This super group no longer exists. Your changes were not saved.",
  );
});

test("deleting what is still used is refused, with what uses it", async ({
  page,
  gamma,
  request,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  await test.step("a super group with groups is kept", async () => {
    const response = await rpc(
      page,
      gamma.url,
      "SuperGroupsService/DeleteSuperGroup",
      { id: DIGIT },
    );
    expect(await failure(response)).toEqual({
      code: "failed_precondition",
      message:
        "The super group has groups. Delete them before deleting the super group.",
    });
  });

  await test.step("a super group that a client authority gives an authority to is kept", async () => {
    const superGroup = await createSuperGroup(page, gamma.url);
    const client = await createOfficialClient(page, gamma.url);
    await rpcJson(page, gamma.url, "ClientsService/CreateClientAuthority", {
      client,
      name: "e2eauthority",
      members: { superGroupIds: [superGroup] },
    });

    const response = await rpc(
      page,
      gamma.url,
      "SuperGroupsService/DeleteSuperGroup",
      { id: superGroup },
    );
    expect(await failure(response)).toEqual({
      code: "failed_precondition",
      message:
        "Client authorities still use this super group. Remove it from them before deleting the super group.",
    });
    await rpcJson(page, gamma.url, "SuperGroupsService/GetSuperGroup", {
      id: superGroup,
    });
  });

  await test.step("a super group that is all that keeps a client from everyone is kept", async () => {
    const only = await createSuperGroup(page, gamma.url);
    const client = await createOfficialClient(page, gamma.url, [only]);

    const response = await rpc(
      page,
      gamma.url,
      "SuperGroupsService/DeleteSuperGroup",
      { id: only },
    );
    expect(await failure(response)).toEqual({
      code: "failed_precondition",
      message:
        "Only members of this super group may sign in to some clients. Without it, everyone could, so delete those clients first.",
    });
    expect(await restrictionsOf(page, gamma.url, client)).toEqual([only]);

    const one = await createSuperGroup(page, gamma.url);
    const restricted = await createOfficialClient(page, gamma.url, [
      one,
      DIGIT,
    ]);
    await rpcJson(page, gamma.url, "SuperGroupsService/DeleteSuperGroup", {
      id: one,
    });
    expect(await restrictionsOf(page, gamma.url, restricted)).toEqual([DIGIT]);
  });

  await test.step("a super group type that super groups have is kept", async () => {
    const response = await rpc(
      page,
      gamma.url,
      "SuperGroupTypesService/DeleteSuperGroupType",
      { type: "board" },
    );
    expect(await failure(response)).toEqual({
      code: "failed_precondition",
      message:
        "Super groups still have this type. Change their type before deleting it.",
    });
  });

  await test.step("a super group type that an info api key shows is kept, until the key is deleted", async () => {
    const type = await createSuperGroupType(page, gamma.url);
    const key = await createApiKey(page, gamma.url, "INFO");
    await rpcJson(page, gamma.url, "ApiKeysService/SetApiKeyInfoSettings", {
      id: key,
      superGroupTypes: [type],
    });

    const response = await rpc(
      page,
      gamma.url,
      "SuperGroupTypesService/DeleteSuperGroupType",
      { type },
    );
    expect(await failure(response)).toEqual({
      code: "failed_precondition",
      message:
        "API keys still use this type. Remove it from their settings before deleting it.",
    });

    await rpcJson(page, gamma.url, "ApiKeysService/DeleteApiKey", { id: key });
    expect(
      await rpcErrorCode(
        await rpc(page, gamma.url, "ApiKeysService/GetApiKey", { id: key }),
      ),
    ).toBe("not_found");
    await rpcJson(
      page,
      gamma.url,
      "SuperGroupTypesService/DeleteSuperGroupType",
      {
        type,
      },
    );
  });

  await test.step("a super group type that an account scaffold key required managed is kept, until the key is deleted", async () => {
    const type = await createSuperGroupType(page, gamma.url);
    const key = await createApiKey(page, gamma.url, "ACCOUNT_SCAFFOLD");
    await rpcJson(
      page,
      gamma.url,
      "ApiKeysService/SetApiKeyAccountScaffoldSettings",
      { id: key, superGroupTypes: [{ type, requiresManaged: true }] },
    );

    const response = await rpc(
      page,
      gamma.url,
      "SuperGroupTypesService/DeleteSuperGroupType",
      { type },
    );
    expect((await failure(response)).code).toBe("failed_precondition");

    await rpcJson(page, gamma.url, "ApiKeysService/DeleteApiKey", { id: key });
    await rpcJson(
      page,
      gamma.url,
      "SuperGroupTypesService/DeleteSuperGroupType",
      {
        type,
      },
    );
  });

  await test.step("an allowed cid with an activation code stays allowed", async () => {
    const cid = uniqueCid("act").slice(0, 10);
    await rpcJson(page, gamma.url, "AllowListService/AllowCid", { cid });
    const activated = await rpcWith(
      request,
      gamma.url,
      "RegistrationService/ActivateCid",
      { cid },
    );
    expect(activated.ok()).toBe(true);

    const response = await rpc(
      page,
      gamma.url,
      "AllowListService/RemoveAllowedCid",
      { cid },
    );
    expect(await failure(response)).toEqual({
      code: "failed_precondition",
      message:
        "This cid has an activation code. Delete the code on the activation codes page first.",
    });
    const { allowedCids } = await rpcJson<{ allowedCids?: { cid: string }[] }>(
      page,
      gamma.url,
      "AllowListService/ListAllowedCids",
    );
    expect(allowedCids?.map((allowed) => allowed.cid)).toContain(cid);
  });
});
