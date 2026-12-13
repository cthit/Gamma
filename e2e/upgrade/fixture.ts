import type { Page } from "@playwright/test";
import { articleByHeading } from "../helpers/a11y";
import { submitUserClientWithApiKey } from "../helpers/client-api";
import {
  startGammaInstance,
  stopGammaInstance,
  type GammaInstance,
} from "../gamma-setup";
import { defined } from "../helpers/defined";
import { startMockGamma } from "../helpers/gamma";
import { sql } from "../helpers/sql";
import { expect, testWithEnvironment } from "../helpers/test-fixtures";

export { expect };
const legacy = {
  image: defined(
    process.env["GAMMA_UPGRADE_IMAGE"],
    "a Gamma image using schema v18",
  ),
  startupTimeoutMs: 180_000,
};

export const test = testWithEnvironment.extend<{
  upgrade: {
    original: GammaInstance;
    stop: () => Promise<void>;
    restart: (target?: "v18" | "candidate") => Promise<void>;
  };
}>({
  upgrade: async ({ env }, use) => {
    const original = await startMockGamma(env, legacy);
    const { url } = original;
    let current: GammaInstance | undefined = original;
    const stop = async () => {
      if (current) await stopGammaInstance(current);
      current = undefined;
    };
    const restart = async (target: "v18" | "candidate" = "candidate") => {
      await stop();
      current = await startGammaInstance(env, {
        ...(target === "v18" ? legacy : {}),
        waitForAdminCredentials: false,
        restartOnPort: Number(new URL(url).port),
        env: { ADMIN_SETUP: "false" },
      });
      if (target === "v18") expect(await version()).toBe("18");
      else expect(Number(await version())).toBeGreaterThan(18);
    };
    const version = () =>
      sql(
        env.postgres,
        "SELECT max(version::int) FROM flyway_schema_history WHERE success",
      );
    try {
      expect(await version()).toBe("18");
      await use({ original, restart, stop });
    } finally {
      await stop();
    }
  },
});

export async function createLegacyClient(
  page: Page,
  url: string,
  name = "Upgrade client",
) {
  const client = await submitUserClientWithApiKey(page, url, name);
  const credentials = articleByHeading(page, "Credentials").getByRole("code");
  const clientSecret = (await credentials.first().innerText()).trim();
  const header = (
    await credentials.filter({ hasText: "pre-shared" }).first().innerText()
  ).trim();
  return {
    ...client,
    clientSecret,
    header: header.replace(/^Authorization: /, ""),
  };
}
