import { defineConfig } from "@playwright/test";
import config from "./playwright.config";

export default defineConfig({
  ...config,
  testDir: "./upgrade",
  workers: 1,
  use: { ...config.use, actionTimeout: 30_000 },
  timeout: 420_000,
});
