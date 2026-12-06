import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

test("hovering a link preloads its page, but never sends the fields of a form the link is in", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  const requested: string[] = [];
  page.on("request", (request) => requested.push(request.url()));

  // A link outside any form is preloaded on hover.
  await Promise.all([
    page.waitForRequest((request) =>
      new URL(request.url()).pathname.endsWith("/groups"),
    ),
    page
      .getByRole("navigation", { name: "Main" })
      .getByRole("link", { name: "Groups", exact: true })
      .hover(),
  ]);

  // Each post link on home sits in the form for your own post name. Hovering it
  // must not send that form, CSRF token included, in a GET URL.
  await page
    .getByRole("main")
    .getByRole("link", { name: "Chairman", exact: true })
    .first()
    .hover();
  await page.waitForTimeout(1000);
  expect(
    requested.filter(
      (url) => url.includes("_csrf=") || url.includes("postNames"),
    ),
  ).toEqual([]);
});
