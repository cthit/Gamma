import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { holdCalls } from "../../helpers/hold-calls";

// While a call runs whose answer is shown once, such as resetting how a user signs in, the page
// keeps the user on it. An action of another card that would lead elsewhere meanwhile, such as
// going to the list after deleting the user, stays on the page instead, and is done all the same:
// its card isn't left busy for good.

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
  page.on("dialog", (dialog) => {
    void (dialog.type() === "confirm" ? dialog.accept() : dialog.dismiss());
  });

  const releaseReset = await holdCalls(page, "PeopleService/ResetSignIn");
  await articleByHeading(page, "How the user signs in")
    .getByRole("button", { name: "Reset sign-in and generate recovery link" })
    .click();
  const path = new URL(page.url()).pathname;

  const deleted = page.waitForResponse((response) =>
    response.url().endsWith("/rpc/gamma.web.v1.PeopleService/DeleteUser"),
  );
  await remove.click();
  expect((await deleted).ok()).toBe(true);
  // The page keeps the admin, and the card is done with deleting: it can be used again, or the
  // page has found that the user is gone.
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
