import path from "node:path";
import {
  startGammaInstance,
  type GammaEnvironment,
  type GammaInstance,
  type GammaStartOptions,
} from "../gamma-setup";

export async function startDefaultGamma(
  env: GammaEnvironment,
): Promise<GammaInstance> {
  return startGammaInstance(env);
}

export async function startMockGamma(
  env: GammaEnvironment,
  options: GammaStartOptions = {},
): Promise<GammaInstance> {
  return startGammaInstance(env, {
    waitForBootstrapApiKeys: true,
    ...options,
    env: {
      PRODUCTION: "true",
      IS_MOCKING: "true",
      MOCK_DATA_RESOURCE: "file:/tmp/e2e-mock.json",
      ...options.env,
    },
    filesToCopy: [
      {
        source: path.resolve(
          __dirname,
          "..",
          "fixtures",
          "mock",
          "e2e-mock.json",
        ),
        target: "/tmp/e2e-mock.json",
      },
      ...(options.filesToCopy ?? []),
    ],
  });
}

/** The admin that Gamma created when it started, which tests sign in as. */
export function adminCredentials(gamma: GammaInstance): {
  cid: string;
  password: string;
} {
  const { adminCid, adminPassword } = gamma;
  if (adminCid === undefined || adminPassword === undefined) {
    throw new Error("Gamma was started without waiting for its admin");
  }
  return { cid: adminCid, password: adminPassword };
}
