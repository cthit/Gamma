import { randomUUID } from "node:crypto";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import {
  authorizeClientWithPkce,
  createUserClientViaUi,
  exchangeCode,
} from "../../helpers/oauth";
import { uniqueLabel } from "../../helpers/strings";

test("Deny consumes just the displayed request even when a second tab approves", async ({
  page,
  gamma,
  request,
}) => {
  await login(page, gamma.url, "mscott", "password1337", "Boss");
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    uniqueLabel("Denial"),
  );
  const start = async () => {
    const state = randomUUID();
    const url = new URL("/oauth2/authorize", gamma.url);
    url.search = new URLSearchParams({
      response_type: "code",
      client_id: client.clientId,
      redirect_uri: client.redirectUri,
      scope: "openid profile email",
      state,
    }).toString();
    await page.goto(url.toString());
    await expect(page.getByRole("button", { name: "Deny" })).toBeVisible();
    return state;
  };

  const decline = async (state: string) => {
    const accept = await page
      .getByRole("button", { name: "Authorize" })
      .evaluate((button) => {
        const form = (button as HTMLButtonElement).form;
        if (!form) throw new Error("Missing consent form");
        const data = new URLSearchParams();
        for (const [name, value] of new FormData(form)) {
          if (typeof value !== "string")
            throw new Error("Non-text consent field");
          data.append(name, value);
        }
        return data.toString();
      });
    await page.getByRole("button", { name: "Deny" }).click();
    await page.waitForURL("**/oauth2/callback**");
    const result = new URL(page.url()).searchParams;
    expect(result.get("state")).toBe(state);
    expect(result.has("code")).toBe(false);
    expect(result.get("error")).toBe("access_denied");
    const replay = await page.request.post(gamma.url + "/oauth2/authorize", {
      data: accept,
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      maxRedirects: 0,
    });
    expect(replay.status()).toBe(400);
  };
  await decline(await start());

  const pending = await start();
  const second = await page.context().newPage();
  const approved = await authorizeClientWithPkce(
    second,
    gamma.url,
    client.clientId,
    client.redirectUri,
    { consent: "required" },
  );
  await second.close();
  await decline(pending);
  expect(
    (await exchangeCode(request, gamma.url, client, approved)).status(),
  ).toBe(200);
});
