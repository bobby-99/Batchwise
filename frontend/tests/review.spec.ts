import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
for (const mobile of [false, true]) {
  test(mobile ? "mobile" : "desktop", async ({ page }) => {
    await page.setViewportSize(
      mobile ? { width: 390, height: 844 } : { width: 1440, height: 1000 },
    );
    const findings: string[] = [];
    for (const dark of [false, true]) {
      for (const view of ["overview", "order", "recall"]) {
        await page.goto("/#" + view);
        await page.locator("h1").waitFor();
        if (dark && (await page.getByLabel("Use dark mode").count()))
          await page.getByLabel("Use dark mode").click();
        await page.evaluate(async () => {
          await document.fonts.ready;
          await Promise.all([...document.images].map((i) => i.decode()));
        });
        const name = view + (mobile ? "-mobile" : "") + (dark ? "-dark" : "");
        await page.screenshot({
          path: "review/" + name + ".png",
          fullPage: true,
        });
        expect(
          await page.evaluate(() => document.documentElement.scrollWidth),
        ).toBeLessThanOrEqual(mobile ? 390 : 1440);
        const result = await new AxeBuilder({ page })
          .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
          .analyze();
        for (const issue of result.violations)
          findings.push(
            name +
              " " +
              issue.id +
              " " +
              issue.nodes[0].target +
              " " +
              issue.nodes[0].failureSummary,
          );
        if (view === "overview") {
          await page.getByRole("button", { name: /AMX-2416/ }).press("Enter");
          await expect(page.locator("[aria-live]")).toContainText("100 units");
        }
        if (view === "order") {
          await page.locator("summary").press("Enter");
          await expect(page.locator(".shelf")).toBeVisible();
        }
        if (view === "recall") {
          await page.getByRole("button", { name: "Pending 2" }).press("Enter");
          await expect(page.locator(".recipient")).toHaveCount(2);
          await page.locator(".recipient").first().press("Enter");
          await expect(page.locator(".extra")).toBeVisible();
        }
      }
    }
    expect(findings).toEqual([]);
  });
}
