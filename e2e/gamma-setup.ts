import {
  GenericContainer,
  Network,
  StartedNetwork,
  StartedTestContainer,
  Wait,
} from "testcontainers";
import path from "node:path";
import { access, mkdir, rename, rm } from "node:fs/promises";
import { execFile } from "node:child_process";
import { createServer } from "node:net";
import { StartedPostgreSqlContainer } from "@testcontainers/postgresql";
import { StartedRedisContainer } from "@testcontainers/redis";
import { registerMailbox } from "./helpers/mail";
import { waitForLoginReady } from "./helpers/readiness";
import { getDefaultSigningKey } from "./helpers/signing-keys";

export interface GammaInstance {
  container: StartedTestContainer;
  url: string;
  adminCid?: string;
  adminPassword?: string;
  apiKeys?: Partial<Record<GammaBootstrapApiKeyType, GammaApiKeyCredentials>>;
}

export interface GammaEnvironment {
  network: StartedNetwork;
  postgres: StartedPostgreSqlContainer;
  redis: StartedRedisContainer;
  gotify: StartedTestContainer;
}

export interface GammaFileToCopy {
  source: string;
  target: string;
  mode?: number;
}

export interface GammaStartOptions {
  image?: string;
  startupTimeoutMs?: number;
  env?: Record<string, string>;
  filesToCopy?: GammaFileToCopy[];
  restartOnPort?: number;
  uploads?: string;
  waitForAdminCredentials?: boolean;
  waitForBootstrapApiKeys?: boolean;
}

export interface GammaApiKeyCredentials {
  id: string;
  token: string;
}

export type GammaBootstrapApiKeyType =
  "INFO" | "ACCOUNT_SCAFFOLD" | "ALLOW_LIST";

let instanceCounter = 0;
const generatedTlsDir = path.resolve(__dirname, ".generated", "tls");
const tlsFilePrefix = `localhost-${process.pid}`;
const generatedTlsCertificatePath = path.join(
  generatedTlsDir,
  `${tlsFilePrefix}.crt`,
);
const generatedTlsPrivateKeyPath = path.join(
  generatedTlsDir,
  `${tlsFilePrefix}.key`,
);
let localhostTlsFilesPromise: Promise<boolean> | undefined;

const database = {
  POSTGRES_DB: "postgres",
  POSTGRES_USER: "postgres",
  POSTGRES_PASSWORD: "postgres",
};

function dependency(image: string, alias: string) {
  const name = alias === "db" ? "POSTGRES" : alias.toUpperCase();
  return new GenericContainer(image)
    .withNetworkAliases(alias)
    .withLogConsumer((stream) => {
      stream.on("data", (line) => {
        console.log(`[${name}] ${line}`);
      });
      stream.on("err", (line) => {
        console.error(`[${name}] ${line}`);
      });
    });
}

function postgresContainer() {
  const image = process.env["GAMMA_TEST_POSTGRES_IMAGE"] ?? "postgres:16";
  return dependency(image, "db")
    .withEnvironment(database)
    .withCommand([
      "postgres",
      "-c",
      "shared_preload_libraries=pg_stat_statements",
    ])
    .withStartupTimeout(120_000)
    .withWaitStrategy(
      Wait.forSuccessfulCommand(
        'pg_isready -h localhost -U "$POSTGRES_USER" -d "$POSTGRES_DB"',
      ),
    );
}

function redisContainer() {
  const image = process.env["GAMMA_TEST_REDIS_IMAGE"] ?? "redis:5.0";
  return dependency(image, "redis")
    .withStartupTimeout(120_000)
    .withWaitStrategy(Wait.forLogMessage("Ready to accept connections"));
}

function gotifyContainer() {
  return dependency("cthit/gotify:latest", "gotify")
    .withEnvironment({
      "GOTIFY_PRE-SHARED-KEY": "123abc",
      "GOTIFY_MOCK-MODE": "true",
      "GOTIFY_DEBUG-MODE": "true",
      GOTIFY_PORT: "80",
      "GOTIFY_MAX-MAIL-SIZE": "20000000",
    })
    .withWaitStrategy(Wait.forLogMessage("Serving application on port 80"));
}

export async function startDependencies(): Promise<GammaEnvironment> {
  const network = await new Network().start();
  const started: StartedTestContainer[] = [];
  async function start(container: GenericContainer) {
    const service = await container.withNetwork(network).start();
    started.push(service);
    return service;
  }

  try {
    const postgres = new StartedPostgreSqlContainer(
      await start(postgresContainer()),
      database.POSTGRES_DB,
      database.POSTGRES_USER,
      database.POSTGRES_PASSWORD,
    );
    const redis = new StartedRedisContainer(await start(redisContainer()));
    const gotify = await start(gotifyContainer());
    return { network, postgres, redis, gotify };
  } catch (error) {
    await stopServices(network, started).catch((cleanupError: unknown) => {
      console.error("Could not clean up after failed test setup", cleanupError);
    });
    throw error;
  }
}

export async function startGammaInstance(
  env: GammaEnvironment,
  options: GammaStartOptions = {},
): Promise<GammaInstance> {
  if (options.restartOnPort !== undefined) {
    return startGammaOnPort(env, options, options.restartOnPort);
  }
  for (let attempt = 1; ; attempt++) {
    const port = await findFreePort();
    try {
      return await startGammaOnPort(env, options, port);
    } catch (error) {
      if (attempt >= 3 || !portAlreadyBound(error, port)) throw error;
      console.warn(
        "Docker could not bind the selected port. Trying another port.",
      );
    }
  }
}

function portAlreadyBound(error: unknown, port: number): boolean {
  if (!(error instanceof Error)) return false;
  const message = error.message;
  return (
    message.includes(":" + String(port)) &&
    /failed to bind host port|port is already allocated|ports are not available/i.test(
      message,
    ) &&
    /address already in use|port is already allocated/i.test(message)
  );
}

async function startGammaOnPort(
  env: GammaEnvironment,
  options: GammaStartOptions,
  hostPort: number,
): Promise<GammaInstance> {
  const localhostTlsFilesAvailable = await ensureLocalhostTlsFiles();

  const instanceId = instanceCounter++;
  console.log(`Starting Gamma instance ${instanceId}...`);

  const browserOrigin = `https://localhost:${hostPort}`;

  let adminCid: string | undefined;
  let adminPassword: string | undefined;
  let credentialsFound = false;
  const apiKeys: Partial<
    Record<GammaBootstrapApiKeyType, GammaApiKeyCredentials>
  > = {};

  const defaultEnvironment: Record<string, string> = {
    DB_HOST: "db",
    DB_PORT: "5432",
    DB_NAME: database.POSTGRES_DB,
    DB_USER: database.POSTGRES_USER,
    DB_PASSWORD: database.POSTGRES_PASSWORD,
    REDIS_HOST: "redis",
    REDIS_PORT: "6379",
    SERVER_PORT: "8080",
    JAVA_TOOL_OPTIONS: "-XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1",
    GOTIFY_KEY: "123abc",
    GOTIFY_BASE_URL: "http://gotify:80",
    ADMIN_SETUP: "true",
    BASE_URL: browserOrigin,
    PRODUCTION: "true",
    IS_MOCKING: "false",
    SERVER_SSL_ENABLED: "true",
    UPLOAD_FOLDER: "/tmp/uploads/",
    OAUTH2_SIGNING_KEY: getDefaultSigningKey().privateKeyPem,
  };

  if (localhostTlsFilesAvailable) {
    defaultEnvironment["SERVER_SSL_CERTIFICATE"] =
      "file:/tmp/tls/localhost.crt";
    defaultEnvironment["SERVER_SSL_CERTIFICATE_PRIVATE_KEY"] =
      "file:/tmp/tls/localhost.key";
  }

  const tlsFiles: GammaFileToCopy[] = localhostTlsFilesAvailable
    ? [
        {
          source: generatedTlsCertificatePath,
          target: "/tmp/tls/localhost.crt",
          mode: 0o644,
        },
        {
          source: generatedTlsPrivateKeyPath,
          target: "/tmp/tls/localhost.key",
          mode: 0o644,
        },
      ]
    : [];

  const filesToCopy = [...tlsFiles, ...(options.filesToCopy ?? [])];

  let gammaContainerBuilder = new GenericContainer(
    options.image ?? process.env["GAMMA_TEST_IMAGE"] ?? "gamma-app:test",
  )
    .withNetwork(env.network)
    .withNetworkAliases(`gamma-${instanceId}`)
    .withEnvironment({
      ...defaultEnvironment,
      ...options.env,
    })
    .withExposedPorts({ container: 8080, host: hostPort });
  gammaContainerBuilder = options.uploads
    ? gammaContainerBuilder.withBindMounts([
        { source: options.uploads, target: "/tmp/uploads", mode: "rw" },
      ])
    : gammaContainerBuilder.withTmpFs({
        "/tmp/uploads": "rw,noexec,nosuid,size=100m",
      });

  if (options.startupTimeoutMs !== undefined) {
    gammaContainerBuilder = gammaContainerBuilder.withStartupTimeout(
      options.startupTimeoutMs,
    );
  }

  if (filesToCopy.length > 0) {
    gammaContainerBuilder =
      gammaContainerBuilder.withCopyFilesToContainer(filesToCopy);
  }

  const gammaContainer = await gammaContainerBuilder
    .withLogConsumer((stream) => {
      stream.on("data", (line: Buffer | string) => {
        const logLine = String(line);
        console.log(`[GAMMA-${instanceId}] ${logLine}`);

        const adminMatch =
          /Admin user created -> cid:([^,]+),password:(\S+)/.exec(logLine);
        if (adminMatch) {
          adminCid = adminMatch[1];
          adminPassword = adminMatch[2];
          credentialsFound = true;
          console.log(
            `[GAMMA-${instanceId}] Captured admin credentials: cid=${adminCid}`,
          );
        }

        const apiKeyMatch =
          /Api key of type ([A-Z_]+) has been generated with id: ([0-9a-fA-F-]+) and code: (\S+)/.exec(
            logLine,
          );
        if (apiKeyMatch) {
          const keyType = apiKeyMatch[1];
          const keyId = apiKeyMatch[2];
          const keyToken = apiKeyMatch[3];
          if (
            keyType &&
            isGammaBootstrapApiKeyType(keyType) &&
            keyId &&
            keyToken
          ) {
            apiKeys[keyType] = {
              id: keyId,
              token: keyToken,
            };
            console.log(
              `[GAMMA-${instanceId}] Captured ${keyType} api key credentials`,
            );
          }
        }
      });
      stream.on("err", (line) => {
        console.error(`[GAMMA-${instanceId}] ${line}`);
      });
      stream.on("end", () => {
        console.log(`[GAMMA-${instanceId}] Log stream ended`);
      });
    })
    .withWaitStrategy(
      Wait.forHttp("/login", 8080)
        .usingTls()
        .allowInsecure()
        .forStatusCode(200),
    )
    .start();

  const url = browserOrigin;

  console.log(`Gamma instance ${instanceId} started at ${url}`);

  try {
    if (options.waitForAdminCredentials ?? true) {
      const maxWaitTime = 30000;
      if (!(await waitUntil(() => credentialsFound, maxWaitTime))) {
        throw new Error(
          `[GAMMA-${instanceId}] Admin credentials not found in logs after ${maxWaitTime}ms`,
        );
      }
    }

    if (options.waitForBootstrapApiKeys ?? false) {
      const expectedApiKeyTypes: GammaBootstrapApiKeyType[] = [
        "INFO",
        "ACCOUNT_SCAFFOLD",
        "ALLOW_LIST",
      ];
      const maxWaitTime = 30000;
      const captured = () =>
        expectedApiKeyTypes.every((type) => apiKeys[type] !== undefined);
      if (!(await waitUntil(captured, maxWaitTime))) {
        throw new Error(
          `[GAMMA-${instanceId}] Bootstrap api key credentials not found in logs after ${maxWaitTime}ms`,
        );
      }
    }

    await waitForLoginReady(url);
  } catch (error) {
    await gammaContainer.stop();
    throw error;
  }

  registerMailbox(url, env.gotify);

  return {
    container: gammaContainer,
    url,
    ...(adminCid !== undefined ? { adminCid } : {}),
    ...(adminPassword !== undefined ? { adminPassword } : {}),
    ...(Object.keys(apiKeys).length > 0 ? { apiKeys } : {}),
  };
}

async function waitUntil(
  condition: () => boolean,
  timeoutMs: number,
): Promise<boolean> {
  const startTime = Date.now();
  while (!condition() && Date.now() - startTime < timeoutMs) {
    await new Promise((resolve) => setTimeout(resolve, 100));
  }
  return condition();
}

async function findFreePort(): Promise<number> {
  return new Promise((resolve, reject) => {
    const server = createServer();
    server.unref();
    server.on("error", reject);
    server.listen(0, () => {
      const address = server.address();
      if (address === null || typeof address === "string") {
        server.close();
        reject(new Error("Could not find a free port"));
        return;
      }
      const { port } = address;
      server.close(() => {
        resolve(port);
      });
    });
  });
}

export async function stopGammaInstance(
  instance: GammaInstance,
): Promise<void> {
  console.log("Stopping Gamma instance...");
  await instance.container.stop();
}

export async function stopDependencies(env: GammaEnvironment): Promise<void> {
  await stopServices(env.network, [env.gotify, env.redis, env.postgres]);
}

async function stopServices(
  network: StartedNetwork,
  services: StartedTestContainer[],
): Promise<void> {
  const results = await Promise.allSettled(
    services.map((service) => service.stop()),
  );
  await network.stop();
  const failed = results.filter((result) => result.status === "rejected");
  if (failed.length > 0) {
    throw new AggregateError(
      failed.map((result) => result.reason as unknown),
      "Test services failed to stop",
    );
  }
}

function isGammaBootstrapApiKeyType(
  value: string,
): value is GammaBootstrapApiKeyType {
  return (
    value === "INFO" || value === "ACCOUNT_SCAFFOLD" || value === "ALLOW_LIST"
  );
}

async function ensureLocalhostTlsFiles(): Promise<boolean> {
  localhostTlsFilesPromise ??= createOrReuseLocalhostTlsFiles().catch(
    (error: unknown) => {
      localhostTlsFilesPromise = undefined;
      throw error;
    },
  );
  return localhostTlsFilesPromise;
}

async function createOrReuseLocalhostTlsFiles(): Promise<boolean> {
  const [certificateExists, privateKeyExists] = await Promise.all([
    fileExists(generatedTlsCertificatePath),
    fileExists(generatedTlsPrivateKeyPath),
  ]);

  if (certificateExists && privateKeyExists) {
    return true;
  }

  await mkdir(generatedTlsDir, { recursive: true });

  const suffix = `${process.pid}-${Date.now()}-${Math.random().toString(16).slice(2)}`;
  const tempCertificatePath = path.join(
    generatedTlsDir,
    `localhost.${suffix}.crt.tmp`,
  );
  const tempPrivateKeyPath = path.join(
    generatedTlsDir,
    `localhost.${suffix}.key.tmp`,
  );

  try {
    try {
      await runOpenSslGenerateLocalhostCertificate(
        tempCertificatePath,
        tempPrivateKeyPath,
      );
    } catch (error: unknown) {
      if (error instanceof OpenSslMissingError) {
        console.warn(
          "OpenSSL is not available; continuing with app default TLS certificate.",
        );
        return false;
      }
      throw error;
    }

    await rename(tempCertificatePath, generatedTlsCertificatePath);
    await rename(tempPrivateKeyPath, generatedTlsPrivateKeyPath);
    return true;
  } finally {
    await Promise.all([
      rm(tempCertificatePath, { force: true }),
      rm(tempPrivateKeyPath, { force: true }),
    ]);
  }
}

async function fileExists(filePath: string): Promise<boolean> {
  try {
    await access(filePath);
    return true;
  } catch {
    return false;
  }
}

async function runOpenSslGenerateLocalhostCertificate(
  certificatePath: string,
  privateKeyPath: string,
): Promise<void> {
  const args = [
    "req",
    "-x509",
    "-nodes",
    "-newkey",
    "rsa:2048",
    "-sha256",
    "-days",
    "3650",
    "-subj",
    "/CN=localhost",
    "-addext",
    "subjectAltName=DNS:localhost,IP:127.0.0.1",
    "-keyout",
    privateKeyPath,
    "-out",
    certificatePath,
  ];

  await new Promise<void>((resolve, reject) => {
    execFile(
      "openssl",
      args,
      { encoding: "utf8" },
      (error, _stdout, stderr) => {
        if (error) {
          if (error.code === "ENOENT") {
            reject(new OpenSslMissingError("OpenSSL command was not found"));
            return;
          }
          reject(
            new Error(
              `Failed to generate localhost TLS certificate with OpenSSL: ${stderr}`,
            ),
          );
          return;
        }

        resolve();
      },
    );
  });
}

class OpenSslMissingError extends Error {}
