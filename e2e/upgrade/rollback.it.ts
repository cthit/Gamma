import { createHash } from "node:crypto";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { GenericContainer, Wait } from "testcontainers";
import type { GammaEnvironment } from "../gamma-setup";
import { login } from "../helpers/auth";
import { signal } from "../helpers/hold-calls";
import { authorizeClientWithPkce, exchangeCode } from "../helpers/oauth";
import { getDefaultSigningKey } from "../helpers/signing-keys";
import { sql } from "../helpers/sql";
import { createLegacyClient, expect, test } from "./fixture";

async function databaseDigest({ postgres }: GammaEnvironment) {
  const result = await postgres.exec([
    "pg_dump",
    "-U",
    postgres.getUsername(),
    "-d",
    postgres.getDatabase(),
  ]);
  if (result.exitCode !== 0) throw new Error(result.stderr);
  const dump = result.stdout.replace(/^\\(?:un)?restrict .*$/gm, "");
  return createHash("sha256").update(dump).digest("hex");
}

async function startWithCollision(env: GammaEnvironment, url: string) {
  const stopped = signal();
  const instance = await new GenericContainer(
    process.env["GAMMA_TEST_IMAGE"] ?? "gamma-app:test",
  )
    .withNetwork(env.network)
    .withAutoRemove(false)
    .withEnvironment({
      ADMIN_SETUP: "false",
      BASE_URL: url,
      UPLOAD_FOLDER: "/tmp/uploads/",
      JAVA_TOOL_OPTIONS: "-XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1",
      OAUTH2_SIGNING_KEY: getDefaultSigningKey().privateKeyPem,
    })
    .withLogConsumer((stream) => {
      stream.on("end", () => {
        stopped.resolve();
      });
      stream.on("error", stopped.reject);
      stream.resume();
    })
    .withWaitStrategy(
      Wait.forLogMessage(
        "Multiple accounts use the same case-insensitive email address",
      ),
    )
    .start();
  try {
    await stopped.promise;
  } finally {
    await instance.stop();
  }
}

test("a late migration failure leaves the entire v18 database, session and pending grant usable for a retry", async ({
  page,
  request,
  upgrade,
  env,
}) => {
  const { url } = upgrade.original;
  const query = (statement: string) => sql(env.postgres, statement);
  const preflight = await readFile(
    path.resolve(__dirname, "../../operations/check-email-identities.sql"),
    "utf8",
  );
  await login(page, url, "mscott", "password1337", "Boss");
  const client = await createLegacyClient(page, url);
  const pending = await authorizeClientWithPkce(
    page,
    url,
    client.clientId,
    client.redirectUri,
    { consent: "required" },
  );

  await upgrade.stop();
  await query(
    "UPDATE g_user SET email='PBeesly@example.org' WHERE cid='jhalpert'",
  );
  expect(await query(preflight)).toBe("{jhalpert,pbeesly}");
  const before = await databaseDigest(env);
  await startWithCollision(env, url);
  expect(await databaseDigest(env)).toEqual(before);
  await upgrade.restart("v18");
  await page.goto(url);
  await expect(page.getByText("Hey, Boss!")).toBeVisible();
  expect(await query(preflight)).toBe("{jhalpert,pbeesly}");

  await upgrade.stop();
  await query(
    "UPDATE g_user SET email='jhalpert@example.org' WHERE cid='jhalpert'",
  );
  expect(await query(preflight)).toBe("");
  await upgrade.restart();
  await page.goto(url);
  await expect(page.getByText("Hey, Boss!")).toBeVisible();
  const exchanged = await exchangeCode(request, url, client, pending);
  expect(exchanged.status()).toBe(200);
});
