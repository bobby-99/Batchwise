import { defineConfig } from "@playwright/test";
export default defineConfig({
  testDir: "tests",
  timeout: 90000,
  workers: 1,
  use: {
    baseURL: "http://127.0.0.1:5178",
    reducedMotion: "reduce",
    launchOptions: process.platform === "win32" ? { channel: "chrome" } : {},
  },
  webServer: {
    command:
      "npx wrangler pages dev dist --port 5178 --ip 127.0.0.1 --binding API_ORIGIN=http://127.0.0.1:18084 --compatibility-date 2026-01-01" +
      (process.env.BATCHWISE_TEST_PROXY?.match(/^[a-f0-9]{64}$/)
        ? " --binding PROXY_SECRET=" + process.env.BATCHWISE_TEST_PROXY
        : ""),
    env: { WRANGLER_SEND_METRICS: "false" },
    url: "http://127.0.0.1:5178",
    timeout: 90000,
  },
});
