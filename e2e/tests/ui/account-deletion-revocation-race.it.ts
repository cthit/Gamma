import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { addPasskey } from "../../helpers/passkeys";
import { rpc, rpcJson } from "../../helpers/rpc";
import type { Page } from "@playwright/test";

/** Changes something after signing in, so that the session has used its credentials. */
async function uploadAvatar(page: Page): Promise<void> {
  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: Buffer.from(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9l8AAAAASUVORK5CYII=",
      "base64",
    ),
  });
  await page
    .getByRole("button", { name: "Upload avatar", exact: true })
    .click();
  await expect(
    page.getByText("You have uploaded a new avatar", { exact: true }),
  ).toBeVisible();
}

async function addDeletionRacePasskey(
  page: Page,
  baseUrl: string,
): Promise<void> {
  await page.goto(`${baseUrl}/me/security`);
  await addPasskey(page, "Deletion race device");
  await expect(
    page.getByRole("row", { name: /Deletion race device/ }),
  ).toBeVisible();
}

for (const { scenario, clearPassword, password, prepare } of [
  {
    scenario: "password credentials",
    clearPassword: true,
    password: "password1337",
    prepare: () => Promise.resolve(),
  },
  {
    scenario: "passkey credentials",
    clearPassword: true,
    password: "",
    prepare: addDeletionRacePasskey,
  },
  {
    scenario: "a revoked password session",
    clearPassword: false,
    password: "password1337",
    prepare: uploadAvatar,
  },
]) {
  test(`account deletion rechecks ${scenario} after waiting for a concurrent recovery`, async ({
    page,
    gamma,
    env,
  }) => {
    const sql = async (statement: string) => {
      const result = await env.postgres.exec([
        "psql",
        "-U",
        "postgres",
        "-d",
        "postgres",
        "-v",
        "ON_ERROR_STOP=1",
        "-At",
        "-c",
        statement,
      ]);
      expect(result.exitCode, result.stderr).toBe(0);
      return result.stdout.trim();
    };
    await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
    await prepare(page, gamma.url);
    await page.goto(`${gamma.url}/delete-your-account`);
    await expect(
      page.getByRole("button", { name: "Delete the account", exact: true }),
    ).toBeVisible();
    // Read before recovery holds the user's row, so that only the deletion waits for it.
    const { csrfToken } = await rpcJson<{ csrfToken: string }>(
      page,
      gamma.url,
      "SessionService/GetSession",
    );
    // Keep recovery's credential/session changes uncommitted while deletion
    // passes request authorization. It must check again after obtaining the lock.
    const recovery = sql(`
      SET application_name = 'gamma-recovery-race';
      BEGIN;
      UPDATE g_user SET ${clearPassword ? "password=NULL," : ""} sessions_revoked_at=clock_timestamp() WHERE cid='jhalpert';
      SELECT pg_sleep(6);
      COMMIT;
    `);
    await expect
      .poll(() =>
        sql(
          "SELECT count(*) FROM pg_stat_activity WHERE application_name='gamma-recovery-race' AND wait_event='PgSleep'",
        ),
      )
      .toBe("1");
    const deletion = rpc(
      page,
      gamma.url,
      "AccountDeletionService/DeleteAccount",
      {
        password,
        clientDataDeleted: true,
      },
      { csrf: false, headers: { "X-CSRF-TOKEN": csrfToken } },
    );
    await expect
      .poll(() =>
        sql(
          "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query ILIKE '%g_user%' AND application_name<>'gamma-recovery-race'",
        ),
      )
      .toBe("1");
    await recovery;
    const response = await deletion;
    expect(response.status()).toBeLessThan(500);
    // A deleted account is the only successful answer.
    expect(response.ok()).toBe(false);
    expect(await sql("SELECT count(*) FROM g_user WHERE cid='jhalpert'")).toBe(
      "1",
    );
  });
}
