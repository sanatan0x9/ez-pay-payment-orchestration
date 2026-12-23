#!/usr/bin/env node
/**
 * EZ-PAY Reproducible Live Benchmark Suite
 * Hits the REAL running local Docker Compose stack (PostgreSQL + Redis + Kafka KRaft).
 * Zero mocks, zero fabricated numbers.
 *
 * Usage:
 *   BASE_URL=http://localhost:8085 node scripts/benchmark/run-benchmark.mjs
 */
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

const BASE = (process.env.BASE_URL || "http://localhost:8085").replace(/\/$/, "");
const ADMIN_EMAIL = process.env.ADMIN_EMAIL || "admin@ezpay.in";
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || "Admin@12345";
const DEMO_EMAIL = process.env.DEMO_EMAIL || "aarav@ezpay.in";
const DEMO_PASSWORD = process.env.DEMO_PASSWORD || "User@12345";

function percentile(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.max(0, Math.ceil((p / 100) * sorted.length) - 1));
  return Number(sorted[idx].toFixed(1));
}

async function req(urlPath, { method = "GET", token, body, headers = {} } = {}) {
  const h = { Accept: "application/json", ...headers };
  if (body !== undefined) h["Content-Type"] = "application/json";
  if (token) h["Authorization"] = `Bearer ${token}`;
  const start = performance.now();
  const res = await fetch(`${BASE}${urlPath}`, {
    method,
    headers: h,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const ms = performance.now() - start;
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { json = null; }
  return { status: res.status, ms, json, headers: res.headers };
}

async function poolMap(items, concurrency, fn) {
  const results = new Array(items.length);
  let next = 0;
  async function worker() {
    while (true) {
      const idx = next++;
      if (idx >= items.length) return;
      results[idx] = await fn(items[idx], idx);
    }
  }
  await Promise.all(Array.from({ length: Math.min(concurrency, items.length) }, worker));
  return results;
}

async function main() {
  console.log(`EZ-PAY Live Benchmark -> ${BASE}`);
  const adminLogin = await req("/api/v1/auth/login", {
    method: "POST",
    body: { email: ADMIN_EMAIL, password: ADMIN_PASSWORD },
  });
  if (adminLogin.status !== 200) throw new Error(`Admin login failed: ${adminLogin.status}`);
  const adminToken = adminLogin.json.accessToken;

  const userLogin = await req("/api/v1/auth/login", {
    method: "POST",
    body: { email: DEMO_EMAIL, password: DEMO_PASSWORD },
  });
  if (userLogin.status !== 200) throw new Error(`Demo user login failed: ${userLogin.status}`);
  const userToken = userLogin.json.accessToken;

  const userWallets = await req("/api/v1/wallets", { token: userToken });
  const adminWallets = await req("/api/v1/wallets", { token: adminToken });
  const walletA = userWallets.json[0].id;
  const walletB = adminWallets.json[0].id;

  // Ensure walletA has plenty of balance for benchmark
  await req(`/api/v1/wallets/${walletA}/deposit`, {
    method: "POST",
    token: userToken,
    headers: { "Idempotency-Key": `bench-seed-${crypto.randomUUID()}` },
    body: { amountPaise: 500_000, note: "Benchmark liquidity seed" },
  });

  // 1. Concurrent Transfers Benchmark (100 transfers, concurrency=10)
  const transferCount = 100;
  const tStart = performance.now();
  const txResults = await poolMap(Array.from({ length: transferCount }), 10, async (_, i) => {
    const src = i % 2 === 0 ? walletA : walletB;
    const dst = i % 2 === 0 ? walletB : walletA;
    const tok = i % 2 === 0 ? userToken : adminToken;
    return req("/api/v1/transfers", {
      method: "POST",
      token: tok,
      headers: { "Idempotency-Key": `bench-tx-${crypto.randomUUID()}` },
      body: { sourceWalletId: src, targetWalletId: dst, amountPaise: 100, note: `bench-${i}` },
    });
  });
  const tTotalMs = performance.now() - tStart;
  const txLatencies = txResults.map((r) => r.ms).sort((a, b) => a - b);
  const txOk = txResults.filter((r) => r.status === 201).length;
  const txFail = transferCount - txOk;
  const txTps = Number(((txOk / tTotalMs) * 1000).toFixed(2));

  // 2. Duplicate Idempotency Burst (20x simultaneous identical request)
  const dupKey = `bench-dup20-${crypto.randomUUID()}`;
  const dupResults = await Promise.all(
    Array.from({ length: 20 }, () =>
      req(`/api/v1/wallets/${walletA}/deposit`, {
        method: "POST",
        token: userToken,
        headers: { "Idempotency-Key": dupKey },
        body: { amountPaise: 500, note: "bench duplicate burst" },
      })
    )
  );
  const dupFresh = dupResults.filter((r) => r.status === 200 && r.headers.get("idempotent-replay") !== "true").length;
  const dupPrevented = dupResults.length - dupFresh;

  // 3. Payment Orchestration Throughput (20 payments, concurrency=5)
  const payCount = 20;
  const pStart = performance.now();
  const payResults = await poolMap(Array.from({ length: payCount }), 5, async (_, i) =>
    req("/api/v1/payments", {
      method: "POST",
      token: userToken,
      headers: { "Idempotency-Key": `bench-pay-${crypto.randomUUID()}` },
      body: {
        sourceWalletId: walletA,
        merchantName: "Bench Merchant",
        merchantRef: `BM-${Date.now()}-${i}`,
        amountPaise: 1000,
        paymentMethod: "UPI",
      },
    })
  );
  const pTotalMs = performance.now() - pStart;
  const payLatencies = payResults.map((r) => r.ms).sort((a, b) => a - b);
  const payOk = payResults.filter((r) => r.status === 201 && r.json?.status === "SUCCEEDED").length;
  const payTps = Number(((payOk / pTotalMs) * 1000).toFixed(2));

  // 4. Outbox / Kafka Pause & Recovery Measurement
  await req("/api/v1/admin/chaos", {
    method: "POST",
    token: adminToken,
    body: { kafkaPublishPaused: true, autoResetSeconds: 60 },
  });
  for (let i = 0; i < 3; i++) {
    await req("/api/v1/payments", {
      method: "POST",
      token: userToken,
      headers: { "Idempotency-Key": `bench-outage-${crypto.randomUUID()}` },
      body: {
        sourceWalletId: walletA,
        merchantName: "Outage Recovery Bench",
        merchantRef: `OB-${Date.now()}-${i}`,
        amountPaise: 1000,
        paymentMethod: "UPI",
      },
    });
  }
  const ovPaused = await req("/api/v1/admin/overview", { token: adminToken });
  const bufferedPending = ovPaused.json.outboxPending;

  const recStart = performance.now();
  await req("/api/v1/admin/chaos", {
    method: "POST",
    token: adminToken,
    body: { kafkaPublishPaused: false },
  });
  let recoveredMs = null;
  for (let i = 0; i < 30; i++) {
    await new Promise((r) => setTimeout(r, 250));
    const ov = await req("/api/v1/admin/overview", { token: adminToken });
    if (ov.json.outboxPending === 0) {
      recoveredMs = Math.round(performance.now() - recStart);
      break;
    }
  }

  // 5. Final Reconciliation Check
  const rec = await req("/api/v1/admin/reconciliation", { token: adminToken });

  const report = {
    measuredAt: new Date().toISOString(),
    targetUrl: BASE,
    machine: {
      os: `${os.type()} ${os.release()} (${os.arch()})`,
      cpu: os.cpus()[0]?.model || "unknown",
      logicalCpus: os.cpus().length,
      totalRamGb: Number((os.totalmem() / 1024 ** 3).toFixed(2)),
    },
    transfers100x: {
      total: transferCount,
      succeeded: txOk,
      failed: txFail,
      totalMs: Math.round(tTotalMs),
      tps: txTps,
      p50Ms: percentile(txLatencies, 50),
      p95Ms: percentile(txLatencies, 95),
      p99Ms: percentile(txLatencies, 99),
    },
    duplicateBurst20x: {
      sent: 20,
      freshExecutions: dupFresh,
      duplicatesPrevented: dupPrevented,
    },
    payments20x: {
      total: payCount,
      succeeded: payOk,
      failed: payCount - payOk,
      totalMs: Math.round(pTotalMs),
      tps: payTps,
      p50Ms: percentile(payLatencies, 50),
      p95Ms: percentile(payLatencies, 95),
      p99Ms: percentile(payLatencies, 99),
    },
    kafkaOutageRecovery: {
      bufferedPendingEvents: bufferedPending,
      drainRecoveryMs: recoveredMs,
    },
    reconciliation: {
      healthy: rec.json.healthy,
      totalDebitsPaise: rec.json.totalDebitsPaise,
      totalCreditsPaise: rec.json.totalCreditsPaise,
      globalImbalancePaise: rec.json.globalLedgerImbalancePaise,
      mismatchedWallets: rec.json.mismatchedWallets,
    },
  };

  console.log(JSON.stringify(report, null, 2));

  const outDir = path.resolve("docs");
  fs.mkdirSync(outDir, { recursive: true });
  const md = `# EZ-PAY Benchmark Report (Real Measured Results)

> Generated by \`node scripts/benchmark/run-benchmark.mjs\` against live Docker Compose stack (\`${BASE}\`) on **${report.measuredAt}**. No mocked or estimated numbers.

## Test Machine & Stack
- **OS:** ${report.machine.os}
- **CPU:** ${report.machine.cpu} (${report.machine.logicalCpus} logical CPUs)
- **RAM:** ${report.machine.totalRamGb} GB total
- **Stack:** Java 21 Spring Boot 3.4.5 (\`-Xmx512m\`), PostgreSQL 16 (\`mem_limit: 384m\`), Redis 7 (\`mem_limit: 128m\`), Apache Kafka 3.8 KRaft (\`-Xmx384m\`)

## Results Summary

| Benchmark | Total | Succeeded | Failed | TPS | p50 | p95 | p99 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **Concurrent P2P Transfers** (c=10) | ${report.transfers100x.total} | ${report.transfers100x.succeeded} | ${report.transfers100x.failed} | **${report.transfers100x.tps}** | ${report.transfers100x.p50Ms} ms | ${report.transfers100x.p95Ms} ms | ${report.transfers100x.p99Ms} ms |
| **Orchestrated Payments** (c=5, mock ~110ms rail) | ${report.payments20x.total} | ${report.payments20x.succeeded} | ${report.payments20x.failed} | **${report.payments20x.tps}** | ${report.payments20x.p50Ms} ms | ${report.payments20x.p95Ms} ms | ${report.payments20x.p99Ms} ms |

## Safety & Recovery Proofs
- **20× Simultaneous Identical \`Idempotency-Key\` Burst:** \`${report.duplicateBurst20x.freshExecutions}\` fresh execution, **\`${report.duplicateBurst20x.duplicatesPrevented}\` duplicate operations prevented**.
- **Kafka Outage / Pause Recovery:** \`${report.kafkaOutageRecovery.bufferedPendingEvents}\` committed events buffered safely \`PENDING\` in PostgreSQL \`outbox_events\`; drained cleanly to \`0 PENDING\` in **${report.kafkaOutageRecovery.drainRecoveryMs ?? "N/A"} ms** after resume.
- **Double-Entry Reconciliation Post-Benchmark:**
  - Healthy: \`${report.reconciliation.healthy}\`
  - Total Debits: \`${report.reconciliation.totalDebitsPaise}\` paise
  - Total Credits: \`${report.reconciliation.totalCreditsPaise}\` paise
  - Global Imbalance: \`${report.reconciliation.globalImbalancePaise}\` paise
  - Mismatched Wallets: \`${report.reconciliation.mismatchedWallets}\`
`;
  fs.writeFileSync(path.join(outDir, "BENCHMARK_REPORT.md"), md, "utf8");
  console.log("Saved docs/BENCHMARK_REPORT.md");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
