import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { defined } from "../../helpers/defined";

test("pages and dialogs work under a policy that allows nothing inline", async ({
  page,
  gamma,
}) => {
  const violations: string[] = [];
  page.on("console", (message) => {
    if (/Content Security Policy|Trusted Type/i.test(message.text())) {
      violations.push(message.text());
    }
  });
  page.on("pageerror", (error) => violations.push(error.message));

  const response = await page.goto(`${gamma.url}/login`);
  const policy =
    defined(response, "the response of the page").headers()[
      "content-security-policy"
    ] ?? "";
  for (const directive of [
    "default-src 'none'",
    "script-src 'self'",
    "style-src 'self'",
    "img-src 'self'",
    "require-trusted-types-for 'script'",
    "trusted-types 'none'",
    "frame-ancestors 'none'",
  ]) {
    expect(policy).toContain(directive);
  }
  expect(policy).not.toContain("unsafe-");
  expect(policy).not.toContain("nonce-");

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  for (const path of ["/images?x", "/imagesfoo", "/images/nope"]) {
    const answer = await page.goto(`${gamma.url}${path}`);
    expect(
      defined(answer, `the response of ${path}`).headers()[
        "content-security-policy"
      ],
      path,
    ).toBe(policy);
  }
  for (const path of ["/groups", "/users", "/posts", "/me/security", "/"]) {
    await page.goto(`${gamma.url}${path}`);
    await expect(
      page.getByRole("main").getByRole("heading", { level: 2 }).first(),
    ).toBeVisible();
  }

  const rootOverflow = () =>
    page.evaluate(() => getComputedStyle(document.documentElement).overflowY);
  await page.keyboard.press("ControlOrMeta+k");
  await expect(page.getByRole("dialog")).toBeVisible();
  await expect.poll(rootOverflow).toBe("hidden");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toBeHidden();
  await expect.poll(rootOverflow).not.toBe("hidden");

  expect(violations).toEqual([]);
});
