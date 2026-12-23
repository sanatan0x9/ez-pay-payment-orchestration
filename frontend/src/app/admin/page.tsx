"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import {
  AlertCircle,
  CheckCircle2,
  ExternalLink,
  Flame,
  RefreshCw,
  Search,
  ShieldCheck,
} from "lucide-react";
import { AppShell } from "@/components/AppShell";
import { Money } from "@/components/Money";
import { StatusBadge } from "@/components/StatusBadge";
import { DateTimeText } from "@/components/DateTimeText";
import { apiRequest, ApiClientError, HEALTH_URL, SWAGGER_URL } from "@/lib/api";
import { shortId } from "@/lib/format";
import type {
  AdminOverview,
  AuditLogItem,
  ChaosMode,
  DeadLetterRecord,
  OutboxEvent,
  PageResponse,
  Payment,
  ReconciliationReport,
} from "@/lib/types";

type PaymentFilter = "ALL" | "FAILED" | "PENDING" | "REFUNDED" | "SUCCEEDED";

export default function AdminPage() {
  const [overview, setOverview] = useState<AdminOverview | null>(null);
  const [reconcile, setReconcile] = useState<ReconciliationReport | null>(null);
  const [payments, setPayments] = useState<Payment[]>([]);
  const [outbox, setOutbox] = useState<OutboxEvent[]>([]);
  const [dlt, setDlt] = useState<DeadLetterRecord[]>([]);
  const [audits, setAudits] = useState<AuditLogItem[]>([]);

  const [paymentFilter, setPaymentFilter] = useState<PaymentFilter>("ALL");
  const [searchQuery, setSearchQuery] = useState("");
  const [onlyDiscrepancies, setOnlyDiscrepancies] = useState(false);

  const [banner, setBanner] = useState<{ type: "ok" | "err"; text: string } | null>(null);
  const [loading, setLoading] = useState(true);
  const [chaosBusy, setChaosBusy] = useState(false);

  async function loadPayments(filter: PaymentFilter, q: string) {
    const params = new URLSearchParams({ filter, size: "20" });
    if (q.trim()) params.set("q", q.trim());
    const res = await apiRequest<PageResponse<Payment>>(`/api/v1/admin/payments?${params.toString()}`);
    setPayments(res.data.items);
  }

  async function loadAll() {
    setLoading(true);
    try {
      const [ov, rc, ob, dl, au] = await Promise.all([
        apiRequest<AdminOverview>("/api/v1/admin/overview"),
        apiRequest<ReconciliationReport>("/api/v1/admin/reconciliation"),
        apiRequest<PageResponse<OutboxEvent>>("/api/v1/admin/outbox?size=15"),
        apiRequest<PageResponse<DeadLetterRecord>>("/api/v1/admin/dlt?size=10"),
        apiRequest<PageResponse<AuditLogItem>>("/api/v1/admin/audit-logs?size=15"),
      ]);
      setOverview(ov.data);
      setReconcile(rc.data);
      setOutbox(ob.data.items);
      setDlt(dl.data.items);
      setAudits(au.data.items);
      await loadPayments(paymentFilter, searchQuery);
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Failed to load admin console",
      });
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadAll();
  }, []);

  async function applyFilter(nextFilter: PaymentFilter, nextQuery = searchQuery) {
    setPaymentFilter(nextFilter);
    try {
      await loadPayments(nextFilter, nextQuery);
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Failed to filter payments",
      });
    }
  }

  async function updateGateway(
    gatewayCode: string,
    payload: { enabled?: boolean; chaosMode?: ChaosMode; resetCircuitBreaker?: boolean }
  ) {
    setBanner(null);
    try {
      await apiRequest(`/api/v1/admin/gateways/${gatewayCode}`, {
        method: "PATCH",
        body: payload,
      });
      setBanner({ type: "ok", text: `Updated ${gatewayCode}.` });
      await loadAll();
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Failed to update gateway",
      });
    }
  }

  async function toggleKafkaPause(paused: boolean) {
    setChaosBusy(true);
    setBanner(null);
    try {
      await apiRequest("/api/v1/admin/chaos", {
        method: "POST",
        body: { kafkaPublishPaused: paused, autoResetSeconds: 120 },
      });
      setBanner({
        type: "ok",
        text: paused
          ? "Kafka outbox publishing paused (auto-resets in 120s). New events buffer durably in PostgreSQL."
          : "Kafka outbox publishing resumed. Buffered events will drain cleanly.",
      });
      await loadAll();
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Chaos toggle failed",
      });
    } finally {
      setChaosBusy(false);
    }
  }

  async function runRollbackSimulation() {
    setChaosBusy(true);
    setBanner(null);
    try {
      const res = await apiRequest<{ rolledBackCleanly: boolean; detail: string }>(
        "/api/v1/admin/chaos/simulate-rollback",
        { method: "POST" }
      );
      setBanner({
        type: res.data.rolledBackCleanly ? "ok" : "err",
        text: res.data.detail,
      });
      await loadAll();
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Rollback simulation failed",
      });
    } finally {
      setChaosBusy(false);
    }
  }

  async function resetAllChaos() {
    setChaosBusy(true);
    setBanner(null);
    try {
      await apiRequest("/api/v1/admin/chaos/reset", { method: "POST" });
      setBanner({ type: "ok", text: "All gateways reset to NORMAL, circuit breakers CLOSED, Kafka publishing resumed." });
      await loadAll();
    } catch (err) {
      setBanner({
        type: "err",
        text: err instanceof ApiClientError ? err.message : "Chaos reset failed",
      });
    } finally {
      setChaosBusy(false);
    }
  }

  const visibleReconcileItems = reconcile
    ? onlyDiscrepancies
      ? reconcile.items.filter((i) => !i.matched)
      : reconcile.items
    : [];

  return (
    <AppShell
      title="Admin & Reconciliation Console"
      subtitle="Double-entry invariants, transaction filters, controlled chaos simulator, outbox/Kafka status, and audit logs."
      requireAdmin
    >
      <div className="space-y-6">
        {banner && (
          <div
            role="status"
            className={`rounded-lg border p-3.5 text-sm flex items-center gap-2 ${
              banner.type === "err"
                ? "bg-rose-50 border-rose-200 text-rose-800"
                : "bg-emerald-50 border-emerald-200 text-emerald-800"
            }`}
          >
            {banner.type === "err" ? <AlertCircle className="w-4 h-4 shrink-0" /> : <CheckCircle2 className="w-4 h-4 shrink-0" />}
            <span>{banner.text}</span>
          </div>
        )}

        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap gap-2 text-xs">
            <Link href="/docs" className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 font-medium text-slate-700 hover:bg-slate-50">
              Architecture &amp; Benchmarks
            </Link>
            <a href={SWAGGER_URL} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 rounded-lg border border-slate-300 bg-white px-3 py-1.5 font-medium text-slate-700 hover:bg-slate-50">
              Swagger UI <ExternalLink className="w-3 h-3" />
            </a>
            <a href={HEALTH_URL} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 rounded-lg border border-slate-300 bg-white px-3 py-1.5 font-medium text-slate-700 hover:bg-slate-50">
              Actuator Health <ExternalLink className="w-3 h-3" />
            </a>
          </div>
          <button
            type="button"
            onClick={() => void loadAll()}
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} /> Refresh Telemetry
          </button>
        </div>

        {overview && (
          <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
            <div className="rounded-xl bg-white border border-slate-200 p-4">
              <div className="text-xs text-slate-500">Ledger Integrity</div>
              <div className="mt-2 flex items-center gap-2 font-semibold text-sm">
                <ShieldCheck className={`w-5 h-5 shrink-0 ${overview.ledgerHealthy ? "text-emerald-600" : "text-rose-600"}`} />
                {overview.ledgerHealthy ? "BALANCED (0 drift)" : "DRIFT DETECTED"}
              </div>
            </div>
            <div className="rounded-xl bg-white border border-slate-200 p-4">
              <div className="text-xs text-slate-500">Fee Revenue Pool</div>
              <div className="mt-1 text-xl font-bold"><Money paise={overview.feeRevenuePaise} /></div>
            </div>
            <div className="rounded-xl bg-white border border-slate-200 p-4">
              <div className="text-xs text-slate-500">In-Flight Escrow</div>
              <div className="mt-1 text-xl font-bold"><Money paise={overview.escrowBalancePaise} /></div>
            </div>
            <div className="rounded-xl bg-white border border-slate-200 p-4">
              <div className="text-xs text-slate-500">
                Outbox / DLT ({overview.kafkaMode || "ACTIVE"})
              </div>
              <div className="mt-1 text-sm font-semibold tabular-nums">
                {overview.outboxPublished} pub · {overview.outboxPending} pend · {overview.deadLetterCount} DLT
              </div>
            </div>
          </div>
        )}

        {/* Controlled Chaos Engineering Simulator */}
        {overview && (
          <div className="rounded-xl bg-white border border-slate-200 p-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="font-semibold text-slate-900 flex items-center gap-2">
                <Flame className="w-4 h-4 text-orange-600" /> Controlled Chaos Engineering Simulator
              </h2>
              <span className="text-[11px] font-mono text-slate-500">
                ROLE_ADMIN · Safe &amp; Auto-Resetting · Ledger-Invariant Preserving
              </span>
            </div>
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                disabled={chaosBusy}
                onClick={() => void toggleKafkaPause(!overview.kafkaPublishPaused)}
                className={`rounded-lg px-3 py-2 text-xs font-semibold border transition disabled:opacity-60 ${
                  overview.kafkaPublishPaused
                    ? "bg-emerald-600 text-white border-emerald-600 hover:bg-emerald-700"
                    : "bg-amber-50 text-amber-900 border-amber-300 hover:bg-amber-100"
                }`}
              >
                {overview.kafkaPublishPaused ? "Resume Kafka Outbox Publishing" : "Pause Kafka Publishing (Outbox Backlog Demo)"}
              </button>
              <button
                type="button"
                disabled={chaosBusy}
                onClick={() => void runRollbackSimulation()}
                className="rounded-lg border border-slate-300 bg-white text-slate-800 px-3 py-2 text-xs font-semibold hover:bg-slate-50 disabled:opacity-60"
              >
                Simulate Mid-Tx Rollback (Atomicity Probe)
              </button>
              <button
                type="button"
                disabled={chaosBusy}
                onClick={() => void resetAllChaos()}
                className="rounded-lg bg-slate-950 text-white px-3 py-2 text-xs font-semibold hover:bg-slate-800 disabled:opacity-60"
              >
                Reset All Chaos Controls
              </button>
            </div>
          </div>
        )}

        {/* Filtered Transactions & Correlation Search */}
        <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-100 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="font-semibold text-slate-900">Transactions &amp; Correlation Search</h2>
              <div className="flex flex-wrap gap-1.5">
                {(["ALL", "FAILED", "PENDING", "REFUNDED", "SUCCEEDED"] as PaymentFilter[]).map((f) => (
                  <button
                    key={f}
                    type="button"
                    onClick={() => void applyFilter(f)}
                    className={`px-2.5 py-1 rounded-full text-[11px] font-medium border transition ${
                      paymentFilter === f
                        ? "bg-slate-950 text-white border-slate-950"
                        : "bg-white text-slate-600 border-slate-200 hover:bg-slate-50"
                    }`}
                  >
                    {f === "REFUNDED" ? "Refunded / Partial" : f}
                  </button>
                ))}
              </div>
            </div>
            <form
              onSubmit={(e) => {
                e.preventDefault();
                void applyFilter(paymentFilter, searchQuery);
              }}
              className="flex gap-2"
            >
              <div className="relative flex-1">
                <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
                <input
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  placeholder="Search by correlation ID, request ID, merchant ref, gateway ref, or payment UUID…"
                  className="w-full rounded-lg border border-slate-300 pl-8 pr-3 py-1.5 text-xs"
                />
              </div>
              <button
                type="submit"
                className="rounded-lg bg-slate-900 text-white px-4 py-1.5 text-xs font-medium hover:bg-slate-800"
              >
                Search
              </button>
            </form>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-xs">
              <thead className="bg-slate-50 text-slate-500 uppercase tracking-wider">
                <tr>
                  <th className="px-4 py-2.5 text-left">Merchant</th>
                  <th className="px-4 py-2.5 text-left">Correlation ID</th>
                  <th className="px-4 py-2.5 text-left">Rail</th>
                  <th className="px-4 py-2.5 text-left">Status</th>
                  <th className="px-4 py-2.5 text-right">Amount</th>
                  <th className="px-4 py-2.5 text-right">Trace</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {payments.map((p) => (
                  <tr key={p.id} className="hover:bg-slate-50">
                    <td className="px-4 py-2.5">
                      <div className="font-medium text-slate-900">{p.merchantName}</div>
                      <div className="font-mono text-[10px] text-slate-500">{p.merchantRef}</div>
                    </td>
                    <td className="px-4 py-2.5 font-mono text-[11px] text-slate-600">{shortId(p.correlationId)}</td>
                    <td className="px-4 py-2.5 font-mono text-[11px] text-slate-600 whitespace-nowrap">{p.selectedGateway || "—"}</td>
                    <td className="px-4 py-2.5 whitespace-nowrap"><StatusBadge value={p.status} /></td>
                    <td className="px-4 py-2.5 text-right"><Money paise={p.amountPaise} /></td>
                    <td className="px-4 py-2.5 text-right whitespace-nowrap">
                      <Link href={`/payments/${p.id}`} className="font-semibold text-emerald-700 hover:underline">
                        View Trace
                      </Link>
                    </td>
                  </tr>
                ))}
                {payments.length === 0 && (
                  <tr>
                    <td colSpan={6} className="px-4 py-6 text-center text-slate-400">
                      No payments match the active filter/search.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>

        {overview && (
          <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-100">
              <h2 className="font-semibold text-slate-900">Gateway Routing &amp; Chaos Controls (Simulated Adapters)</h2>
            </div>
            <div className="divide-y divide-slate-100">
              {overview.gateways.map((g) => (
                <div key={g.gatewayCode} className="p-5 flex flex-wrap items-center justify-between gap-4">
                  <div>
                    <div className="font-mono font-semibold text-sm text-slate-900">{g.gatewayCode}</div>
                    <div className="text-xs text-slate-500 mt-0.5">
                      {g.displayName} · Priority {g.priority} · {(g.feeBps / 100).toFixed(2)}% fee · Methods: {g.supportedMethods}
                    </div>
                    <div className="mt-2 flex flex-wrap items-center gap-2 text-xs">
                      <StatusBadge value={g.enabled ? "ACTIVE" : "FROZEN"} />
                      <StatusBadge value={g.circuitState} />
                      <span className="text-slate-500 tabular-nums">
                        req={g.totalRequests} · fail={g.totalFailures}
                        {typeof g.successRatePct === "number" ? ` · ok=${g.successRatePct.toFixed(1)}%` : ""}
                      </span>
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <select
                      aria-label={`Chaos mode for ${g.gatewayCode}`}
                      value={g.chaosMode}
                      onChange={(e) => void updateGateway(g.gatewayCode, { chaosMode: e.target.value as ChaosMode })}
                      className="rounded-lg border border-slate-300 px-2.5 py-1.5 text-xs bg-white"
                    >
                      <option value="NORMAL">NORMAL</option>
                      <option value="PENDING_ASYNC">PENDING_ASYNC</option>
                      <option value="TIMEOUT">TIMEOUT</option>
                      <option value="SERVER_ERROR">SERVER_ERROR</option>
                      <option value="DECLINED">DECLINED</option>
                    </select>
                    <button
                      type="button"
                      onClick={() => void updateGateway(g.gatewayCode, { enabled: !g.enabled })}
                      className="rounded-lg border border-slate-300 px-3 py-1.5 text-xs font-medium hover:bg-slate-50"
                    >
                      {g.enabled ? "Disable" : "Enable"}
                    </button>
                    <button
                      type="button"
                      onClick={() => void updateGateway(g.gatewayCode, { resetCircuitBreaker: true })}
                      className="rounded-lg bg-slate-900 text-white px-3 py-1.5 text-xs font-medium hover:bg-slate-800"
                    >
                      Reset Breaker
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}

        {reconcile && (
          <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-100 flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-3">
                <h2 className="font-semibold text-slate-900">Double-Entry Reconciliation Audit</h2>
                <button
                  type="button"
                  onClick={() => setOnlyDiscrepancies((v) => !v)}
                  className={`px-2.5 py-1 rounded-full text-[11px] font-medium border transition ${
                    onlyDiscrepancies
                      ? "bg-rose-600 text-white border-rose-600"
                      : "bg-white text-slate-600 border-slate-200 hover:bg-slate-50"
                  }`}
                >
                  {onlyDiscrepancies ? "Showing Discrepancies Only" : "Filter Discrepancies"} ({reconcile.mismatchedWallets})
                </button>
              </div>
              <div className="text-xs text-slate-600 flex flex-wrap items-center gap-2">
                <span>DR <Money paise={reconcile.totalDebitsPaise} /></span>
                <span>· CR <Money paise={reconcile.totalCreditsPaise} /></span>
                <span>· Global Net <Money paise={reconcile.sumAllWalletBalancesPaise} /></span>
              </div>
            </div>
            <div className="overflow-x-auto">
              <table className="w-full text-xs">
                <thead className="bg-slate-50 text-slate-500 uppercase tracking-wider">
                  <tr>
                    <th className="px-4 py-2.5 text-left">Wallet</th>
                    <th className="px-4 py-2.5 text-left">Type</th>
                    <th className="px-4 py-2.5 text-right">Cached</th>
                    <th className="px-4 py-2.5 text-right">Ledger Sum</th>
                    <th className="px-4 py-2.5 text-right">Drift</th>
                    <th className="px-4 py-2.5 text-left">Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {visibleReconcileItems.map((item) => (
                    <tr key={item.walletId}>
                      <td className="px-4 py-2.5 font-medium text-slate-800 whitespace-nowrap">{item.label}</td>
                      <td className="px-4 py-2.5 font-mono text-slate-500 whitespace-nowrap">{item.walletType}</td>
                      <td className="px-4 py-2.5 text-right"><Money paise={item.cachedBalancePaise} /></td>
                      <td className="px-4 py-2.5 text-right"><Money paise={item.ledgerBalancePaise} /></td>
                      <td className="px-4 py-2.5 text-right"><Money paise={item.driftPaise} /></td>
                      <td className="px-4 py-2.5 whitespace-nowrap"><StatusBadge value={item.matched ? "COMPLETED" : "FAILED"} /></td>
                    </tr>
                  ))}
                  {visibleReconcileItems.length === 0 && (
                    <tr>
                      <td colSpan={6} className="px-4 py-6 text-center text-emerald-700 font-medium">
                        Zero reconciliation discrepancies detected across {reconcile.walletsChecked} wallets.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>
        )}

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
          <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-100">
              <h2 className="font-semibold text-slate-900">Transactional Outbox Events</h2>
            </div>
            <div className="divide-y divide-slate-100 max-h-80 overflow-y-auto">
              {outbox.map((ev) => (
                <div key={ev.id} className="px-5 py-3 flex items-center justify-between text-xs gap-2">
                  <div>
                    <div className="font-mono font-medium text-slate-900">{ev.eventType}</div>
                    <div className="text-slate-500">
                      {ev.aggregateType} {shortId(ev.aggregateId)} · retry={ev.retryCount}
                      {ev.correlationId ? ` · corr=${shortId(ev.correlationId)}` : ""}
                    </div>
                  </div>
                  <StatusBadge value={ev.status} />
                </div>
              ))}
              {outbox.length === 0 && (
                <div className="px-5 py-6 text-xs text-slate-400">No outbox events yet.</div>
              )}
            </div>
          </div>

          <div className="rounded-xl bg-white border border-slate-200 overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-100">
              <h2 className="font-semibold text-slate-900">Recent Audit Logs ({dlt.length} DLT)</h2>
            </div>
            <div className="divide-y divide-slate-100 max-h-80 overflow-y-auto">
              {audits.map((a) => (
                <div key={a.id} className="px-5 py-3 text-xs space-y-0.5">
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-mono font-medium text-slate-900">{a.action}</span>
                    <DateTimeText iso={a.createdAt} />
                  </div>
                  <div className="text-slate-600">{a.details}</div>
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    </AppShell>
  );
}
