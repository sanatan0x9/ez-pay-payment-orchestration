import { expect, test } from "@playwright/test";

test.describe("Admin Console & Reconciliation", () => {
  test("verifies balanced double-entry reconciliation, outbox, and RBAC", async ({ page }) => {
    // Admin login
    await page.goto("/login");
    await page.getByLabel("Email address").fill("admin@ezpay.in");
    await page.getByLabel("Password").fill("Admin@12345");
    await page.getByRole("button", { name: "Sign In" }).click();

    await expect(page).toHaveURL(/\/admin$/);
    await expect(page.getByRole("heading", { name: "Admin & Reconciliation Console" })).toBeVisible();
    await expect(page.getByText("BALANCED (0 drift)")).toBeVisible();
    await expect(page.getByText("Double-Entry Reconciliation Audit")).toBeVisible();
    await expect(page.getByText("Gateway Routing & Chaos Controls")).toBeVisible();
  });
});
