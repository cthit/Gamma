import { stopGammaInstance } from "../../gamma-setup";
import { startMockGamma } from "../../helpers/gamma";
import { waitForMailLink } from "../../helpers/mail";
import { sql } from "../../helpers/sql";
import {
  expect,
  testWithEnvironment as test,
} from "../../helpers/test-fixtures";

test("recovery mail survives a delivery outage and a restart without retaining cleartext", async ({
  page,
  env,
}) => {
  const account = "dschrute@example.org";
  const first = await startMockGamma(env, {
    env: { GOTIFY_BASE_URL: "http://127.0.0.1:1" },
  });
  let delivery: string;
  try {
    await page.goto(first.url + "/forgot-password");
    await page.getByLabel("Cid or Email", { exact: true }).fill(account);
    await page.getByRole("button", { name: /reset|send/i }).click();
    await expect
      .poll(() =>
        sql(
          env.postgres,
          `
        SELECT count(*) FROM g_notification_outbox
        WHERE attempts > 0 AND payload IS NOT NULL
          AND payload NOT LIKE '%@example.org%' AND payload NOT LIKE '%forgot-password%'
          AND retry_after < now() + interval '1 minute'
        `,
        ),
      )
      .toBe("1");
    delivery = await sql(
      env.postgres,
      "SELECT delivery_id FROM g_notification_outbox",
    );
  } finally {
    await stopGammaInstance(first);
  }

  const second = await startMockGamma(env, {
    waitForAdminCredentials: false,
    waitForBootstrapApiKeys: false,
  });
  try {
    const link = await waitForMailLink(
      env.gotify,
      first.url,
      account,
      "/forgot-password/finalize",
    );
    const { pathname, search } = new URL(link);
    await page.goto(second.url + pathname + search);
    await expect(page.getByLabel("Password", { exact: true })).toBeVisible();
    await expect
      .poll(() =>
        sql(
          env.postgres,
          `
        SELECT delivery_id FROM g_notification_outbox
        WHERE attempts > 1 AND payload IS NULL
        `,
        ),
      )
      .toBe(delivery);
    expect(
      await sql(env.postgres, "SELECT count(*) FROM g_notification_outbox"),
    ).toBe("1");
  } finally {
    await stopGammaInstance(second);
  }
});
