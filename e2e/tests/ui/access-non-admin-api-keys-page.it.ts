import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { rpc, rpcErrorCode } from "../../helpers/rpc";

test("given a non admin user when opening api keys page then unauthorized is shown", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  await page.goto(`${gamma.url}/api-keys`, { timeout: 30000 });

  await expect(page.getByText("403 - Unauthorized")).toBeVisible({
    timeout: 10000,
  });

  // The methods of the api key pages are turned away as well, also those that change nothing.
  for (const method of ["ListApiKeys", "ListApiKeyTypes"]) {
    const response = await rpc(page, gamma.url, `ApiKeysService/${method}`);
    expect(await rpcErrorCode(response), method).toBe("permission_denied");
  }
});
