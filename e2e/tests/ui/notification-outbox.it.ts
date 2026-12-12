import { stopGammaInstance } from "../../gamma-setup";
import { startMockGamma } from "../../helpers/gamma";
import {
  signInCodeCount,
  waitForMailLink,
  waitForSignInCode,
} from "../../helpers/mail";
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
    const firstId = await sql(
      env.postgres,
      "SELECT delivery_id FROM g_notification_outbox",
    );
    await page.goto(first.url + "/forgot-password");
    await page.getByLabel("Cid or Email", { exact: true }).fill("dschrute");
    await page.getByRole("button", { name: /reset|send/i }).click();
    const replacement = () =>
      sql(
        env.postgres,
        `SELECT delivery_id FROM g_notification_outbox WHERE delivery_id <> '${firstId}' AND attempts > 0`,
      );
    await expect.poll(replacement).not.toBe("");
    delivery = await replacement();
    expect(
      await sql(
        env.postgres,
        "SELECT count(*) FROM g_notification_outbox WHERE payload IS NOT NULL",
      ),
    ).toBe("1");
  } finally {
    await stopGammaInstance(first);
  }

  const second = await startMockGamma(env, {
    restartOnPort: Number(new URL(first.url).port),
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
    await page.goto(link);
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

test("after an outage only the latest code for this sign-in is delivered", async ({
  page,
  env,
}) => {
  const first = await startMockGamma(env, {
    env: { GOTIFY_BASE_URL: "http://127.0.0.1:1" },
  });
  try {
    await page.goto(first.url + "/login");
    await page.getByLabel("Cid or email", { exact: true }).fill("jhalpert");
    await page.getByLabel("Password", { exact: true }).fill("password1337");
    await page.getByRole("button", { name: "Login", exact: true }).click();
    const resend = page.getByRole("button", { name: "Send a new code" });
    await expect(resend).toBeVisible();
    const original = await sql(
      env.postgres,
      "SELECT delivery_id FROM g_notification_outbox",
    );
    expect(original).not.toBe("");
    await expect
      .poll(
        () =>
          sql(
            env.postgres,
            "SELECT expires_at < now() + interval '9 minutes 29 seconds' FROM g_notification_outbox",
          ),
        { timeout: 45000, intervals: [30000, 1000] },
      )
      .toBe("t");
    await resend.click();
    await expect(page).toHaveURL(/\/login\/email\?resent/);
    await expect(resend).toBeVisible();
    expect(
      await sql(
        env.postgres,
        `SELECT count(*) FROM g_notification_outbox WHERE delivery_id='${original}' AND payload IS NOT NULL`,
      ),
    ).toBe("0");
    await sql(
      env.postgres,
      "UPDATE g_notification_outbox SET retry_after=now()",
    );
  } finally {
    await stopGammaInstance(first);
  }
  const second = await startMockGamma(env, {
    restartOnPort: Number(new URL(first.url).port),
    waitForAdminCredentials: false,
    waitForBootstrapApiKeys: false,
  });
  try {
    const code = await waitForSignInCode(second.url, 0);
    await page.goto(second.url + "/login/email");
    await page.getByLabel("Six digit code", { exact: true }).fill(code);
    await page.getByRole("button", { name: "Continue", exact: true }).click();
    await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
    expect(await signInCodeCount(second.url)).toBe(1);
  } finally {
    await stopGammaInstance(second);
  }
});
