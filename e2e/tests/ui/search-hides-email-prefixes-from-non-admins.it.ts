import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { rpc } from "../../helpers/rpc";

test("the search index gives no email prefixes to someone who isn't an admin", async ({
  page,
  gamma,
  env,
}) => {
  const result = await env.postgres.exec([
    "psql",
    "-U",
    "postgres",
    "-d",
    "postgres",
    "-c",
    "UPDATE g_post SET email_prefix='hiddenprefix' WHERE post_id='7bb1db15-730d-4864-bfc3-99abe7c0ccf8'",
  ]);
  expect(result.exitCode).toBe(0);

  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const index = await rpc(page, gamma.url, "SearchService/GetSearchIndex");
  expect(index.ok()).toBe(true);
  const body = await index.text();
  expect(body).toContain("7bb1db15-730d-4864-bfc3-99abe7c0ccf8");
  expect(body).not.toContain("hiddenprefix");
  expect(body).not.toContain("emailPrefix");
});
