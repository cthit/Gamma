import { signal } from "../../helpers/hold-calls";
import type { Locator } from "@playwright/test";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { uniqueLabel } from "../../helpers/strings";

async function submitTwice(field: Locator): Promise<void> {
  await field.evaluate((input: HTMLInputElement) => {
    const form = input.form;
    if (!form) throw new Error("The field is in no form");
    form.requestSubmit();
    form.requestSubmit();
  });
}

test("a post created with a double submit is created once", async ({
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
  await page.goto(`${gamma.url}/posts/create`);
  const enName = uniqueLabel("E2E Once");
  await page
    .getByLabel("Swedish name", { exact: true })
    .fill(uniqueLabel("E2E Sv Once"));
  await page.getByLabel("English name", { exact: true }).fill(enName);
  const creates: string[] = [];
  page.on("request", (request) => {
    if (request.url().endsWith(".PostService/CreatePost"))
      creates.push(request.url());
  });

  await submitTwice(page.getByLabel("English name", { exact: true }));
  await page.waitForURL(/\/posts\/[^/]+$/);
  await expect(page.getByRole("heading", { name: enName })).toBeVisible();
  expect(creates).toHaveLength(1);
});

test("the sign-in form is posted once while the browser leaves the page", async ({
  page,
  gamma,
}) => {
  await page.goto(`${gamma.url}/login`);
  await page.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
  await page.getByLabel("Password", { exact: true }).fill("password1337");

  const posts: string[] = [];
  const { promise: answered, resolve: answer } = signal();
  await page.route(
    (url) => url.pathname === "/login",
    async (route) => {
      if (route.request().method() !== "POST") {
        await route.continue();
        return;
      }
      posts.push(route.request().url());
      await answered;
      await route.continue().catch(() => undefined);
    },
  );
  await page.getByLabel("Password", { exact: true }).focus();
  await page.keyboard.press("Enter");
  await expect.poll(() => posts.length).toBe(1);
  await page.keyboard.press("Enter");
  answer();
  await page.waitForURL((url) => url.pathname !== "/login");
  expect(posts).toHaveLength(1);
});
