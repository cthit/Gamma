import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { createUserClientWithApiKeyViaUi } from "../../helpers/client-api";
import { articleByHeading } from "../../helpers/a11y";
import { allowClipboard, expectCopies } from "../../helpers/clipboard";
import { uniqueLabel } from "../../helpers/strings";

test("given a newly created client when the owner clicks the copy buttons then the credentials are copied to the clipboard", async ({
  page,
  context,
  gamma,
}) => {
  await allowClipboard(context, gamma.url);

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  const client = await createUserClientWithApiKeyViaUi(
    page,
    gamma.url,
    uniqueLabel("E2E Copy"),
  );
  expect(client.clientSecret).not.toBe("");

  const credentials = articleByHeading(page, "Credentials");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(credentials.getByRole("code")).toHaveCount(0);
  await expect(credentials).not.toContainText(client.clientSecret);
  await expect(credentials).not.toContainText(client.apiKeyToken);
  await expectCopies(
    page,
    credentials.getByRole("button", { name: "Copy client secret" }),
    client.clientSecret,
  );
  await expectCopies(
    page,
    credentials.getByRole("button", { name: "Copy API key" }),
    client.apiKeyToken,
  );
  await expectCopies(
    page,
    credentials.getByRole("button", { name: "Copy authorization header" }),
    `Authorization: pre-shared ${client.apiKeyId}:${client.apiKeyToken}`,
  );
  await expect(credentials.getByRole("code")).toHaveCount(0);
  await expectCopies(
    page,
    articleByHeading(page, "Client details").getByRole("button", {
      name: "Copy client id",
    }),
    client.clientId,
  );
});
