import { confirmAction } from "../../helpers/credentials-dialog";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { collectConsoleErrors } from "../../helpers/console-errors";

// Chairman, which members of the mock groups hold.
const CHAIRMAN = "7bb1db15-730d-4864-bfc3-99abe7c0ccf8";

test("given a post that members hold when an admin deletes it then they are told why and the post stays", async ({
  page,
  gamma,
}) => {
  const errors = collectConsoleErrors(page);

  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  await page.goto(`${gamma.url}/posts/${CHAIRMAN}`);
  await expect(
    page.getByRole("heading", { level: 2, name: "Chairman", exact: true }),
  ).toBeVisible();

  await confirmAction(
    page,
    page.getByRole("button", { name: "Delete", exact: true }),
    "Delete post",
  );

  await expect(
    page
      .getByRole("alert")
      .getByText(
        "Members of groups still have this post. Remove them from it first.",
        { exact: true },
      ),
  ).toBeVisible();
  // The page stays usable: the post can still be edited or deleted.
  await expect(page).toHaveURL(`${gamma.url}/posts/${CHAIRMAN}`);
  await expect(
    page.getByRole("button", { name: "Delete", exact: true }),
  ).toBeEnabled();
  await expect(
    page.getByRole("button", { name: "Edit post", exact: true }),
  ).toBeEnabled();

  await page.goto(`${gamma.url}/posts`);
  await expect(
    page.getByRole("link", { name: "Chairman", exact: true }),
  ).toBeVisible();
  expect(errors).toEqual([]);
});
