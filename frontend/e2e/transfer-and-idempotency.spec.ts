import { expect, test } from "@playwright/test";

test.describe("P2P Transfer Flow", () => {
  test("sends an atomic P2P transfer by UPI handle and appears in history", async ({ page }) => {
    await page.goto("/login");
    await page.getByLabel("Email address").fill("aarav@ezpay.in");
    await page.getByLabel("Password").fill("User@12345");
    await page.getByRole("button", { name: "Sign In" }).click();
    await expect(page).toHaveURL(/\/dashboard$/);

    await page.getByRole("link", { name: "Wallets & Transfers" }).click();
    const note = `E2E-Split-${Date.now()}`;

    await page.getByLabel("Recipient UPI Handle or Wallet UUID").fill("priya@ezpay");
    await page.locator("#txAmount").fill("50.00");
    await page.locator("#txNote").fill(note);
    await page.getByRole("button", { name: "Send Instant P2P Transfer" }).click();

    await expect(page.getByRole("status")).toContainText("Transfer completed");
    await expect(page.getByRole("cell", { name: note })).toBeVisible();
  });
});
