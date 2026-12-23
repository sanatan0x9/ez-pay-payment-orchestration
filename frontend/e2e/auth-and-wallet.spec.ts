import { expect, test } from "@playwright/test";

test.describe("Auth & Wallet Lifecycle", () => {
  test("logs in with seeded demo user, views dashboard, and deposits funds", async ({ page }) => {
    await page.goto("/login");

    await page.getByLabel("Email address").fill("aarav@ezpay.in");
    await page.getByLabel("Password").fill("User@12345");
    await page.getByRole("button", { name: "Sign In" }).click();

    await expect(page).toHaveURL(/\/dashboard$/);
    await expect(page.getByRole("heading", { name: "Dashboard" })).toBeVisible();
    await expect(page.getByText("GATEWAY_UPI_ALPHA")).toBeVisible();
    await expect(page.getByText("GATEWAY_PAY_BETA")).toBeVisible();

    await page.getByRole("link", { name: "Wallets & Transfers" }).click();
    await expect(page).toHaveURL(/\/wallets$/);

    await page.getByLabel("Amount (₹ INR)").first().fill("125.50");
    await page.getByLabel("Note").first().fill("Playwright deposit");
    await page.getByRole("button", { name: "Deposit Funds" }).click();

    await expect(page.getByRole("status")).toContainText("Deposited ₹125.50");

    // Replaying the exact same Idempotency-Key triggers Idempotent-Replay: true
    await page.getByRole("button", { name: "Replay Last Key" }).click();
    await expect(page.getByRole("status")).toContainText("Idempotent Replay detected");
  });
});
