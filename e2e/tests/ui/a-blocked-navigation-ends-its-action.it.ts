import { confirmAction, confirmReset } from "../../helpers/credentials-dialog";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { holdCalls } from "../../helpers/hold-calls";

test("deleting a user while their sign-in is reset ends, on the page", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/users`);
  await personWithText(page, "kkapoor").getByRole("link").first().click();
  const details = articleByHeading(page, "User details");
  const remove = details.getByRole("button", {
    name: "Delete user",
    exact: true,
  });
  await expect(remove).toBeEnabled();
  const releaseReset = await holdCalls(page, "PeopleService/ResetSignIn");
  await confirmReset(page, "Reset sign-in");
  const path = new URL(page.url()).pathname;

  const deleted = page.waitForResponse((response) =>
    response.url().endsWith("/rpc/gamma.web.v1.PeopleService/DeleteUser"),
  );
  await confirmAction(page, remove, "Delete user");
  expect((await deleted).ok()).toBe(true);
  await expect(
    details
      .getByRole("button", {
        name: "Delete user",
        exact: true,
        disabled: false,
      })
      .or(page.getByText(/^User with the id: .* was not found\.$/)),
  ).toBeVisible();
  expect(new URL(page.url()).pathname).toBe(path);
  releaseReset();
});
