import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { fileURLToPath } from "node:url";

const project = "bwtest" + randomBytes(8).toString("hex");
const env = { ...process.env, DEMO_ENABLED: "true", LOCAL_PORT: "18084" };
for (const name of [
  "MIGRATOR_PASSWORD",
  "APP_PASSWORD",
  "AUTH_PASSWORD",
  "DEMO_PASSWORD",
  "PUBLISHER_PASSWORD",
  "CONSUMER_PASSWORD",
  "RABBIT_PASSWORD",
  "PROXY_SECRET",
  "JWT_KEY",
]) {
  env[name] = randomBytes(32).toString(name === "JWT_KEY" ? "base64" : "hex");
}
function compose(...args) {
  execFileSync("docker", ["compose", "-p", project, ...args], {
    env,
    cwd: fileURLToPath(new URL("../", import.meta.url)),
    stdio: "inherit",
  });
}
try {
  compose("up", "-d", "--build");
  const result = execFileSync("docker", ["wait", project + "-seed-1"], {
    encoding: "utf8",
    timeout: 210000,
  });
  if (result.trim() !== "0") throw Error("Seed failed");
  for (let i = 0; i < 90; i++) {
    const ok = await fetch("http://127.0.0.1:18084/actuator/health")
      .then((r) => r.ok)
      .catch(() => false);
    if (ok) break;
    if (i === 89) throw Error("Test API did not become healthy");
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }
  execFileSync(
    process.execPath,
    ["node_modules/@playwright/test/cli.js", "test"],
    {
      stdio: "inherit",
      env: {
        ...process.env,
        BATCHWISE_TEST_PASSWORD: env.DEMO_PASSWORD,
        BATCHWISE_TEST_PROXY: env.PROXY_SECRET,
      },
    },
  );
} finally {
  compose("down", "--volumes");
}
