import { defineConfig } from "@playwright/test";
import chromium from "@sparticuz/chromium";

// Uses a Chromium bundled in an npm package because browser downloads are blocked in the build container.
// On a normal machine run `npx playwright install chromium` and set E2E_USE_PLAYWRIGHT_BROWSER=1.
const exe = process.env.E2E_USE_PLAYWRIGHT_BROWSER ? undefined : await chromium.executablePath();
export default defineConfig({
  testDir: "./specs",
  timeout: 90_000,
  globalSetup: "./global-setup.ts",
  workers: 1,
  fullyParallel: false,
  reporter: [["list"], ["json", { outputFile: "results.json" }]],
  use: { baseURL: process.env.E2E_BASE_URL ?? "http://localhost:8080", screenshot: "only-on-failure", trace: "off",
    launchOptions: { executablePath: exe, args: exe ? chromium.args.filter((a: string) => a !== "--single-process" && a !== "--no-zygote") : [] } },
  projects: [{ name: "desktop", use: { viewport: { width: 1280, height: 900 } }, grepInvert: /@phone/ }, { name: "phone", use: { viewport: { width: 390, height: 800 } }, grep: /@phone/ }],
});
