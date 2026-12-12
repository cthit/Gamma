import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

test("a browser whose stored session was left incomplete gets the sign-in page and can sign in again", async ({
  page,
  env,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const cookie = (await page.context().cookies()).find(
    (candidate) => candidate.name === "gamma",
  );
  const sessionId = Buffer.from(cookie?.value ?? "", "base64").toString();
  expect(sessionId).toMatch(/^[0-9a-f-]{36}$/);
  const key = `spring:session:sessions:${sessionId}`;
  const removed = await env.redis.exec([
    "redis-cli",
    "HDEL",
    key,
    "creationTime",
  ]);
  expect(removed.output.trim()).toBe("1");

  const response = await page.goto(`${gamma.url}/me`);
  expect(response?.status()).toBe(200);
  await expect(page.getByLabel("Cid or email", { exact: true })).toBeVisible();
  expect(
    (await env.redis.exec(["redis-cli", "EXISTS", key])).output.trim(),
  ).toBe("0");

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
});
