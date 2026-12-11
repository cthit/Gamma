import { randomUUID } from "node:crypto";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import {
  authorizeClientWithPkce,
  createUserClientViaUi,
  exchangeCode,
} from "../../helpers/oauth";
import { uniqueLabel } from "../../helpers/strings";
import { articleByHeading } from "../../helpers/a11y";
import { rpc, rpcErrorCode } from "../../helpers/rpc";

const PBEESLY_ID = "ec8987d7-4087-461d-bed5-9365086b6e3b";

test("another user cannot read, reset, delete, or change authorities on another user's client", async ({
  page,
  browser,
  request,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    uniqueLabel("Private client"),
  );
  const authorityName = "existing";
  await page.getByLabel("Authority name", { exact: true }).fill(authorityName);
  await articleByHeading(page, "Create client authority")
    .getByRole("button", { name: "Save", exact: true })
    .click();
  await expect(
    page.getByRole("heading", { level: 2, name: authorityName, exact: true }),
  ).toBeVisible();

  const otherContext = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const other = await otherContext.newPage();
    await login(other, gamma.url, "pbeesly", "password1337", "Pam-Pam");
    await expect(
      other.getByRole("link", { name: "Admins", exact: true }),
    ).toHaveCount(0);
    // The client's page shows nothing of it.
    await other.goto(`${gamma.url}/clients/${client.clientUid}`);
    await expect(other.getByText("403 - Unauthorized")).toBeVisible();
    await expect(other.getByText("Client details")).toHaveCount(0);
    await expect(other.getByText(client.clientId)).toHaveCount(0);

    // Calls with the attacker's own session and CSRF token, so denial must come from
    // authorization. A client id that doesn't exist is denied the same way, so guessing ids
    // reveals nothing either.
    const id = client.clientUid;
    const operations = [
      { method: "ClientsService/GetClient", body: { id } },
      { method: "ClientsService/ResetClientSecret", body: { id } },
      {
        method: "ClientsService/CreateClientAuthority",
        body: { client: id, name: "intruder" },
      },
      {
        method: "ClientsService/SetClientAuthorityMembers",
        body: {
          client: id,
          name: authorityName,
          members: { userIds: [PBEESLY_ID] },
        },
      },
      {
        method: "ClientsService/DeleteClientAuthority",
        body: { client: id, name: authorityName },
      },
      { method: "ClientsService/DeleteClient", body: { id } },
      { method: "ClientsService/GetClient", body: { id: randomUUID() } },
    ];
    for (const operation of operations) {
      await test.step(operation.method, async () => {
        const response = await rpc(
          other,
          gamma.url,
          operation.method,
          operation.body,
        );
        expect(await rpcErrorCode(response)).toBe("permission_denied");
        const body = await response.text();
        expect(body).not.toContain(client.clientSecret);
        expect(body).not.toContain(client.clientId);
      });
    }
  } finally {
    await otherContext.close();
  }

  await page.goto(`${gamma.url}/clients/${client.clientUid}`);
  await expect(page.getByText("Client details", { exact: true })).toBeVisible();
  await expect(
    page.getByRole("heading", { level: 2, name: authorityName, exact: true }),
  ).toBeVisible();
  await expect(
    page.getByRole("heading", { level: 2, name: "intruder", exact: true }),
  ).toHaveCount(0);
  await expect(
    articleByHeading(page, authorityName).getByText("No users", {
      exact: true,
    }),
  ).toBeVisible();
  // The original secret still authenticates, proving a denied reset did not mutate it.
  const grant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
    { consent: "required" },
  );
  expect((await exchangeCode(request, gamma.url, client, grant)).status()).toBe(
    200,
  );
});
