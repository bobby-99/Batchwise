import { test, expect, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { readFileSync } from "node:fs";

const file = process.env.BATCHWISE_TEST_ENV || "../.env.k6";
const password =
  process.env.BATCHWISE_TEST_PASSWORD ||
  readFileSync(file, "utf8").match(/^DEMO_PASSWORD=(.+)$/m)?.[1];
if (!password) throw new Error("Missing local test seed");
async function accessible(page: Page) {
  const report = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  expect(
    report.violations.map((v) => [
      v.id,
      v.nodes[0].target,
      v.nodes[0].failureSummary,
    ]),
  ).toEqual([]);
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
}
async function login(page: Page, role: string) {
  await page.goto("/#login");
  await page.getByLabel("Email").fill(role + "@fake.test");
  await page.getByLabel("Password").fill(password!);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("heading", { name: "Orders" })).toBeVisible({
    timeout: 15000,
  });
}
test("order, partial dispatch, receipt and recall across separate sessions", async ({
  browser,
  page,
}) => {
  const sellerContext = await browser.newContext({
    viewport: { width: 1366, height: 900 },
  });
  const seller = await sellerContext.newPage();
  await page.setViewportSize({ width: 390, height: 844 });
  await login(page, "buyer");
  await login(seller, "seller");
  const before = (await page.context().cookies()).find(
    (c) => c.name === "refresh",
  );
  expect(before?.httpOnly).toBeTruthy();
  expect(before?.path).toBe("/api/auth");
  await page.reload();
  await expect(page.getByRole("heading", { name: "Orders" })).toBeVisible();
  expect(
    (await page.context().cookies()).find((c) => c.name === "refresh")
      ?.value !== before?.value,
  ).toBe(true);
  await page.goto("/#work/new");
  await expect(page.getByLabel("Product 1")).toBeVisible();
  await page
    .getByLabel("Product 1")
    .selectOption({ label: "Example tablets, pack of 10" });
  await page.getByLabel("Units").fill("6");
  await accessible(page);
  await page.getByText("Reserve order").click();
  await expect(page.getByText("reserved", { exact: true })).toBeVisible();
  const order = new URL(page.url()).hash;
  await seller.goto("/" + order);
  await seller.getByLabel("Ship from DEMO-001").fill("2");
  await seller.getByText("Ship selected").click();
  await expect(
    seller.getByText("partially shipped", { exact: true }),
  ).toBeVisible();
  await accessible(seller);
  await page.getByText("Refresh", { exact: true }).click();
  await page.getByText("Confirm receipt").click();
  await expect(page.getByText(/^Received /)).toBeVisible();
  await seller.getByText("Ship all remaining").click();
  await expect(seller.getByText("shipped", { exact: true })).toBeVisible();
  await page.goto("/#work/inventory");
  await expect(
    page.getByText("DEMO-001", { exact: true }).last(),
  ).toBeVisible();
  await accessible(page);
  await seller.goto("/#work/inventory");
  seller.once("dialog", (dialog) => dialog.accept());
  await seller.getByRole("button", { name: "Recall", exact: true }).click();
  await expect(seller.getByText("recalled", { exact: true })).toBeVisible();
  await seller.goto("/#work/recalls");
  await expect(seller.getByText("2 received · 4 in transit")).toBeVisible();
  await page.goto("/#work/recalls");
  await page.getByRole("button", { name: "Acknowledge" }).click();
  await expect(page.getByText("Acknowledged", { exact: true })).toBeVisible();
  await accessible(page);
  await page.goto("/#work/audit");
  await expect(page.getByText("shipment · update").first()).toBeVisible();
  await accessible(page);
  for (const section of ["catalogue", "risk", "notifications", "orders"]) {
    await page.goto("/#work/" + section);
    await expect(page.locator(".work h1")).toBeVisible();
    await expect(page.locator(".rule,.blank,.records").first()).toBeVisible();
    await accessible(page);
  }
  await sellerContext.close();
});
test("all four real scenarios including foreign tenant refusal", async ({
  page,
}) => {
  await page.goto("/#checks");
  for (const name of [
    "Last 50 units",
    "Replay a request",
    "Cross a tenant boundary",
    "Trace a recall",
  ]) {
    await page.getByRole("button", { name }).click();
    await page.getByRole("button", { name: "Run check" }).click();
    await expect(page.getByText("Check passed")).toBeVisible({
      timeout: 20000,
    });
    if (name === "Cross a tenant boundary")
      await expect(
        page.locator("summary").filter({ hasText: "404" }),
      ).toHaveCount(1);
    if (name === "Last 50 units")
      await expect(
        page.locator("summary").filter({ hasText: "POST /orders · buyer" }),
      ).toHaveCount(20);
    await accessible(page);
  }
});
test("practice roles and proxy trust boundary", async ({ page, request }) => {
  await page.goto("/#login");
  await page.getByRole("button", { name: "Try seller" }).click();
  await expect(page.getByRole("heading", { name: "Orders" })).toBeVisible();
  await page.goto("/#work/new");
  await expect(page.getByRole("alert")).toContainText("Only pharmacy buyers");
  const rejected = await request.post("/api/auth/demo/BUYER", {
    headers: { origin: "https://untrusted.invalid" },
  });
  expect(rejected.status()).toBe(403);
  const base = "http://127.0.0.1:18084/auth/";
  const csrf = await request.get(base + "csrf");
  const direct = await request.post(base + "demo/BUYER", {
    headers: {
      "X-XSRF-TOKEN": (await csrf.json()).token,
      "X-Batchwise-Visitor": "192.0.2.50",
      "X-Batchwise-Proxy": "invalid",
      "X-Forwarded-For": "192.0.2.50",
    },
  });
  expect(direct.status()).toBe(403);
});
