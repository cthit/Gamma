import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { createUserClientWithApiKeyViaUi } from "../../helpers/client-api";
import { queryCounts, resetQueryCounts, sql } from "../../helpers/sql";

test("client authority details batch approval checks for one or a hundred people", async ({
  page,
  request,
  gamma,
  env,
}) => {
  await login(page, gamma.url, "mscott", "password1337", "Boss");
  const { clientUid, apiKeyId, apiKeyToken } =
    await createUserClientWithApiKeyViaUi(page, gamma.url, "Authority");
  await sql(
    env.postgres,
    `
    INSERT INTO g_client_authority(created_at,client_uid,authority_name)
    VALUES(now(),'${clientUid}','staff');
    INSERT INTO g_user(user_id,cid,nick,first_name,last_name,email,acceptance_year,version,locked,created_at,updated_at)
    SELECT md5('member-'||n)::uuid,'member'||chr(97+n/26)||chr(97+n%26),
           'Staff '||n,'Member','Person','staff-'||n||'@example.org',2022,1,n=101,now(),now()
    FROM generate_series(1,102) n;
    INSERT INTO g_user_approval(created_at,user_id,client_uid)
    SELECT now(),md5('member-'||n)::uuid,'${clientUid}' FROM generate_series(1,101) n;
  `,
  );
  const details = async (count: number) => {
    await sql(
      env.postgres,
      `
        INSERT INTO g_client_authority_user(created_at,user_id,client_uid,authority_name)
        SELECT now(),md5('member-'||n)::uuid,'${clientUid}','staff'
        FROM generate_series(1,102) n WHERE n<=${count} OR n>100 ON CONFLICT DO NOTHING;`,
    );
    await resetQueryCounts(env.postgres);
    const response = await request.get(
      gamma.url + "/api/client/v1/authorities/staff",
      {
        headers: { Authorization: `pre-shared ${apiKeyId}:${apiKeyToken}` },
      },
    );
    expect(response.status()).toBe(200);
    const { users } = (await response.json()) as { users: { nick: string }[] };
    expect(users.map((user) => user.nick).sort()).toEqual(
      Array.from({ length: count }, (_, index) => `Staff ${index + 1}`).sort(),
    );
    const counts = await queryCounts(env.postgres);
    expect(counts.approvals).toBe(1);
    return counts.total;
  };
  const small = await details(1);
  const large = await details(100);
  expect(small).toBeGreaterThan(0);
  expect(large).toBe(small);
  expect(large).toBeLessThanOrEqual(6);
});
