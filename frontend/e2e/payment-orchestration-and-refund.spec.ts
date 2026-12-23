import { expect, test } from "@playwright/test";

test.describe("Payment Orchestration, Failover, Webhook & Refund", () => {
  test("demonstrates timeout failover to secondary rail and full refund", async ({ page }) => {
    await page.goto("/login");
    await page.getByLabel("Email address").fill("aarav@ezpay.in");
    await page.getByLabel("Password").fill("User@12345");
    await page.getByRole("button", { name: "Sign In" }).click();
    await expect(page).toHaveURL(/\/dashboard$/);

    await page.getByRole("link", { name: "Payments" }).click();
    const ref = `E2E-FO-${Date.now()}`;
    await page.getByLabel("Merchant Name").fill("Swiggy E2E");
    await page.getByLabel("Merchant Order Ref").fill(ref);
    await page.locator("#payAmount").fill("200.00");
    await page.getByLabel("Simulated Failure Mode (X-Chaos-Mode)").selectOption("TIMEOUT");
    await page.getByRole("button", { name: "Initiate Payment" }).click();

    await expect(page.getByRole("status")).toContainText("SUCCEEDED via GATEWAY_PAY_BETA (2 attempts)");
    await page.getByRole("link", { name: "Inspect Trace" }).click();

    await expect(page).toHaveURL(/\/payments\/[0-9a-f-]+$/);
    await expect(page.getByText("Gateway Routing Attempts (2)")).toBeVisible();
    await expect(page.getByText("RETRYABLE FAILURE")).toBeVisible();

    // Full refund unwinds settlement + fee to exact zero
    await page.getByRole("button", { name: "Issue Refund" }).click();
    await expect(page.getByRole("status")).toContainText("Refunded ₹200.00");
    await expect(page.getByText("REFUNDED", { exact: true }).first()).toBeVisible();
  });

  test("settles PENDING_ASYNC payment via HMAC-signed simulated webhook", async ({ page }) => {
    await page.goto("/login");
    await page.getByLabel("Email address").fill("aarav@ezpay.in");
    await page.getByLabel("Password").fill("User@12345");
    await page.getByRole("button", { name: "Sign In" }).click();
    await expect(page).toHaveURL(/\/dashboard$/);

    await page.getByRole("link", { name: "Payments" }).click();
    const ref = `E2E-WH-${Date.now()}`;
    await page.getByLabel("Merchant Name").fill("AsyncPay Store");
    await page.getByLabel("Merchant Order Ref").fill(ref);
    await page.locator("#payAmount").fill("100.00");
    await page.getByLabel("Simulated Failure Mode (X-Chaos-Mode)").selectOption("PENDING_ASYNC");
    await page.getByRole("button", { name: "Initiate Payment" }).click();

    await expect(page.getByRole("status")).toContainText("PENDING_GATEWAY");
    await page.getByRole("link", { name: "Inspect Trace" }).click();

    await page.getByRole("button", { name: "Simulate Success Webhook" }).click();
    await expect(page.getByRole("status")).toContainText("Webhook PROCESSED");
    await expect(page.getByText("SUCCEEDED", { exact: true }).first()).toBeVisible();
  });
});
